package com.condoride.api.notification.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.NoticeTexts.Part;
import com.condoride.api.notification.application.PushSender.Outcome;
import com.condoride.api.notification.application.PushSender.Push;
import com.condoride.api.notification.application.PushSender.Result;
import com.condoride.api.notification.application.Recipients.Device;
import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.notification.application.SmsSender.SmsNotSentException;
import com.condoride.api.notification.infrastructure.DeliveryStore;
import com.condoride.api.notification.infrastructure.DeliveryStore.Channel;
import com.condoride.api.notification.infrastructure.DeliveryStore.Delivery;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.ratelimit.RateLimitedException;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.time.TimeConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sends what is due to the phones (technical design §16). Each step has a short transaction of its own: claim, then send
 * without any transaction, then record. Several instances can run it at once, because claimed deliveries are out of
 * reach for the others until their lease ends. An instance that dies after sending leaves the outcome unknown, so the
 * message is sent again: at least once, and the phone shows it once.
 *
 * <p>Logs carry ids, types and error codes only.
 */
@Service
public class MessageDelivery {

	private static final Logger log = LoggerFactory.getLogger(MessageDelivery.class);

	private static final String FAILED = "FAILED";

	private final DeliveryStore deliveries;

	private final Recipients recipients;

	private final MessageSettings settings;

	private final NoticeTexts texts;

	private final NoticeJson json;

	private final QuietHours quietHours;

	private final PushSender push;

	private final SmsSender sms;

	private final RateLimiter rateLimiter;

	private final NotificationProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	MessageDelivery(DeliveryStore deliveries, Recipients recipients, MessageSettings settings, NoticeTexts texts,
			NoticeJson json, QuietHours quietHours, PushSender push, SmsSender sms, RateLimiter rateLimiter,
			NotificationProperties properties, TransactionTemplate tx, Clock clock, Tally tally) {
		this.deliveries = deliveries;
		this.recipients = recipients;
		this.settings = settings;
		this.texts = texts;
		this.json = json;
		this.quietHours = quietHours;
		this.push = push;
		this.sms = sms;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
		tally.startAtZero(SmsSender.TALLY, "kind", "message", "outcome", "accepted");
		tally.startAtZero(SmsSender.TALLY, "kind", "message", "outcome", "failed");
	}

	/** Everything that is due. Pushes first: one that fails for good may turn into an SMS. */
	public void run() {
		Claim claim;
		do {
			claim = claim(Channel.PUSH, PushSender.MAX_BATCH);
			claim.exhausted().forEach(delivery -> failed(delivery, "OUTCOME_UNKNOWN"));
			if (!claim.claimed().isEmpty()) {
				sendPushes(claim.claimed());
			}
		}
		while (claim.found());
		boolean more = true;
		while (more) {
			// One by one, so that the lease only has to cover one call to the provider.
			claim = claim(Channel.SMS, 1);
			claim.exhausted().forEach(delivery -> failed(delivery, "OUTCOME_UNKNOWN"));
			more = claim.found() && claim.claimed().stream().allMatch(this::sendSms);
		}
	}

	private Claim claim(Channel channel, int limit) {
		return tx.execute(status -> {
			Instant now = now();
			List<Delivery> due = deliveries.lockDue(channel, now, limit);
			List<Delivery> claimed = new ArrayList<>();
			List<Delivery> exhausted = new ArrayList<>();
			for (Delivery delivery : due) {
				Instant later = quietHours.postponed(delivery.type(), now, delivery.messageAt(), delivery.expiresAt());
				if (!now.isBefore(delivery.expiresAt())) {
					deliveries.end(delivery, "EXPIRED", null);
				}
				else if (!settings.mayReachPhone(delivery.userId(), delivery.type().category())) {
					deliveries.end(delivery, FAILED, "TURNED_OFF");
				}
				else if (delivery.attempts() >= properties.maxAttempts()) {
					exhausted.add(delivery);
				}
				else if (later != null) {
					deliveries.postpone(delivery.id(), later);
				}
				else if (channel == Channel.SMS && !withinDailyLimit(delivery, now)) {
					deliveries.end(delivery, FAILED, "DAILY_LIMIT");
				}
				else {
					deliveries.claim(delivery.id(), now.plus(properties.lease()));
					claimed.add(delivery.claimed());
				}
			}
			return new Claim(!due.isEmpty(), claimed, exhausted);
		});
	}

	// ------------------------------------------------------------------------------------------------ push

	private void sendPushes(List<Delivery> claimed) {
		Map<UUID, Recipient> byUser = recipients
			.findAll(claimed.stream().map(Delivery::userId).collect(Collectors.toSet()));
		List<Delivery> sending = new ArrayList<>();
		List<Push> batch = new ArrayList<>();
		for (Delivery delivery : claimed) {
			Recipient recipient = byUser.get(delivery.userId());
			Device device = recipient == null ? null : recipient.device(delivery.deviceId()).orElse(null);
			if (device == null) {
				// Signed out, or messages turned off on the phone, since the message was stored.
				failed(delivery, "NO_TOKEN");
				continue;
			}
			sending.add(delivery);
			batch.add(push(delivery, recipient, device));
		}
		if (batch.isEmpty()) {
			return;
		}
		List<Result> results;
		try {
			results = push.send(batch);
		}
		catch (RuntimeException ex) {
			log.error("Push provider failed unexpectedly ({})", ex.getClass().getSimpleName());
			results = batch.stream().map(message -> Result.failed("UNEXPECTED")).toList();
		}
		for (int i = 0; i < sending.size(); i++) {
			record(sending.get(i), batch.get(i), results.get(i));
		}
	}

	private Push push(Delivery delivery, Recipient recipient, Device device) {
		Map<String, Param> params = json.params(delivery.params());
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("type", delivery.type().name());
		data.put("messageId", delivery.messageId().toString());
		if (delivery.target() != null) {
			data.put("target", NoticeJson.targetMembers(json.target(delivery.target())));
		}
		return new Push(delivery.messageId(), delivery.userId(), device.pushToken(), device.platform(),
				channel(delivery.type().category()), texts.render(delivery.type(), Part.TITLE, params, recipient),
				texts.render(delivery.type(), Part.PUSH, params, recipient), data,
				Duration.between(now(), delivery.expiresAt()));
	}

	/** The channels are named in the app ({@code condo-mobile}); users can silence each one on their phone. */
	static String channel(NoticeCategory category) {
		return switch (category) {
			case BOOKING, DRIVING, REMINDER -> "trips";
			case ROUTE_ALERT -> "alerts";
			case ACCOUNT, NEWS -> "default";
		};
	}

	private void record(Delivery delivery, Push message, Result result) {
		tally.count("condoride.push", "outcome", result.outcome().name());
		switch (result.outcome()) {
			case SENT -> deliveries.sent(delivery, result.ref(), null, now());
			case UNREGISTERED -> {
				recipients.forgetToken(delivery.userId(), delivery.deviceId(), message.token());
				failed(delivery, result.errorCode());
			}
			case REJECTED -> failed(delivery, result.errorCode());
			case FAILED -> retryOrFail(delivery, result.errorCode());
		}
	}

	/** Asks the provider what became of the pushes it accepted a while ago: some fail only at Google or Apple. */
	public void readReceipts() {
		Instant now = now();
		List<Delivery> page = List.of();
		do {
			page = deliveries.withoutReceipt(now.minus(properties.receiptUntil()), now.minus(properties.receiptAfter()),
					page.isEmpty() ? null : page.getLast(), PushSender.MAX_RECEIPTS);
			if (!page.isEmpty()) {
				Map<String, Result> receipts = push
					.receipts(page.stream().map(Delivery::providerRef).collect(Collectors.toSet()));
				page.forEach(delivery -> receipt(delivery, receipts.get(delivery.providerRef())));
			}
		}
		while (page.size() == PushSender.MAX_RECEIPTS);
	}

	private void receipt(Delivery sent, Result receipt) {
		if (receipt == null) {
			return;
		}
		if (receipt.outcome() == Outcome.UNREGISTERED) {
			// The receipt does not name the token. A device seen since then may have registered a newer one: keep that.
			// If it is dead too, the next push says so at once.
			recipients.find(sent.userId())
				.flatMap(recipient -> recipient.device(sent.deviceId()))
				.filter(device -> !device.seenSince(sent.sentAt()))
				.ifPresent(device -> recipients.forgetToken(sent.userId(), sent.deviceId(), device.pushToken()));
		}
		tx.executeWithoutResult(status -> {
			if (deliveries.receiptRead(sent, receipt.errorCode()) && receipt.errorCode() != null) {
				log.warn("Push of message {} ({}) did not arrive: {}", sent.messageId(), sent.type(),
						receipt.errorCode());
				smsInstead(sent);
			}
		});
	}

	// ------------------------------------------------------------------------------------------------ SMS

	/** @return {@code false} when the platform's ceiling is reached: the rest has to wait too */
	private boolean sendSms(Delivery delivery) {
		Recipient recipient = recipients.find(delivery.userId()).orElse(null);
		if (recipient == null) {
			failed(delivery, "NO_ACCOUNT");
			return true;
		}
		try {
			rateLimiter.hit("sms:messages", properties.smsPlatform());
			String text = texts.render(delivery.type(), Part.SMS, json.params(delivery.params()), recipient);
			String ref = sms.sendText(recipient.phoneE164(), text);
			countSms(true);
			deliveries.sent(delivery, ref, SmsSegments.count(text), now());
		}
		catch (RateLimitedException ex) {
			log.error("Messages by SMS have reached the ceiling of the platform; the rest waits");
			deliveries.giveBack(delivery, now().plus(ex.retryAfter()));
			return false;
		}
		catch (SmsNotSentException ex) {
			countSms(false);
			if (ex.worthRetrying()) {
				retryOrFail(delivery, ex.errorCode());
			}
			else {
				failed(delivery, ex.errorCode());
			}
		}
		catch (RuntimeException ex) {
			countSms(false);
			log.error("SMS of message {} failed unexpectedly ({})", delivery.messageId(), ex.getClass().getSimpleName());
			retryOrFail(delivery, "UNEXPECTED");
		}
		return true;
	}

	private void countSms(boolean accepted) {
		tally.count(SmsSender.TALLY, "kind", "message", "outcome", accepted ? "accepted" : "failed");
	}

	/** A day is a calendar day in Addis Ababa. The lock keeps two instances from both taking the last one. */
	private boolean withinDailyLimit(Delivery delivery, Instant now) {
		deliveries.lockSmsCount(delivery.userId());
		if (delivery.attempts() > 0) {
			return true;
		}
		Instant today = now.atZone(TimeConfig.ADDIS_ABABA).truncatedTo(ChronoUnit.DAYS).toInstant();
		NoticeCategory category = delivery.type().category();
		return deliveries.smsSince(delivery.userId(), null, today) < properties.smsPerDay()
				&& (category != NoticeCategory.ROUTE_ALERT || deliveries.smsSince(delivery.userId(), category.name(),
						today) < properties.routeAlertSmsPerDay());
	}

	// ------------------------------------------------------------------------------------------------ outcomes

	private void retryOrFail(Delivery delivery, String errorCode) {
		if (delivery.attempts() >= properties.maxAttempts()) {
			failed(delivery, errorCode);
			return;
		}
		deliveries.retry(delivery, errorCode, now().plus(properties.retryAfter().get(delivery.attempts() - 1)));
	}

	private void failed(Delivery delivery, String errorCode) {
		tx.executeWithoutResult(status -> {
			if (deliveries.end(delivery, FAILED, errorCode)) {
				log.warn("{} of message {} ({}) given up: {}", delivery.channel(), delivery.messageId(), delivery.type(),
						errorCode);
				smsInstead(delivery);
			}
		});
	}

	/** Once no device can be reached any more, a critical message goes out by SMS, once. */
	private void smsInstead(Delivery delivery) {
		if (delivery.channel() != Channel.PUSH || !delivery.type().smsFallback()) {
			return;
		}
		// Pushes of one message that fail at the same time wait here for each other, so the last one sees them all.
		deliveries.lockMessage(delivery.messageId());
		Instant now = now();
		Recipient recipient = recipients.find(delivery.userId()).orElse(null);
		if (recipient == null || !now.isBefore(delivery.expiresAt()) || deliveries.hasSms(delivery.messageId())) {
			return;
		}
		Set<String> reachable = recipient.devices()
			.stream()
			.filter(device -> device.seenSince(now.minus(properties.deviceFreshFor())))
			.map(Device::deviceId)
			.collect(Collectors.toSet());
		if (!deliveries.pushMayArrive(delivery.messageId(), reachable)) {
			deliveries.insert(delivery.messageId(), null, now, delivery.expiresAt(), now);
		}
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	/**
	 * @param found whether anything was due, so there may be more
	 * @param exhausted the last attempt was made, but nobody recorded how it ended
	 */
	private record Claim(boolean found, List<Delivery> claimed, List<Delivery> exhausted) {
	}

}
