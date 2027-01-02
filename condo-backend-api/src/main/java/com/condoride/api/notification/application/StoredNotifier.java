package com.condoride.api.notification.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.condoride.api.notification.application.Recipients.Device;
import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.notification.infrastructure.DeliveryStore;
import com.condoride.api.notification.infrastructure.MessageStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.jooq.notification.tables.records.MessagesRecord;
import org.jooq.JSONB;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Writes the message and what should go to which phone; {@link MessageDelivery} sends it after the commit. */
@Service
class StoredNotifier implements Notifier {

	private final MessageStore messages;

	private final DeliveryStore deliveries;

	private final Recipients recipients;

	private final MessageSettings settings;

	private final NoticeJson json;

	private final QuietHours quietHours;

	private final DeliveryTrigger trigger;

	private final NotificationProperties properties;

	private final Clock clock;

	StoredNotifier(MessageStore messages, DeliveryStore deliveries, Recipients recipients, MessageSettings settings,
			NoticeJson json, QuietHours quietHours, DeliveryTrigger trigger, NotificationProperties properties,
			Clock clock) {
		this.messages = messages;
		this.deliveries = deliveries;
		this.recipients = recipients;
		this.settings = settings;
		this.json = json;
		this.quietHours = quietHours;
		this.trigger = trigger;
		this.properties = properties;
		this.clock = clock;
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void send(Notice notice) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		String target = json.target(notice.target());
		MessagesRecord message = new MessagesRecord().setId(Ids.newId())
			.setUserId(notice.userId())
			.setType(notice.type().name())
			.setCategory(notice.type().category().name())
			.setParams(JSONB.valueOf(json.params(notice.params())))
			.setTarget(target == null ? null : JSONB.valueOf(target))
			.setDedupeKey(notice.dedupeKey())
			.setCreatedAt(now);
		if (messages.insert(message) && settings.mayReachPhone(notice.userId(), notice.type().category())) {
			recipients.find(notice.userId()).ifPresent(recipient -> plan(notice, message.getId(), recipient, now));
		}
	}

	private void plan(Notice notice, UUID messageId, Recipient recipient, Instant now) {
		NoticeType type = notice.type();
		Instant expiresAt = notice.usefulUntil() == null ? now.plus(timeToLive(type)) : notice.usefulUntil();
		Instant due = quietHours.firstAttempt(type, now, notice.urgentAt());
		if (!due.isBefore(expiresAt)) {
			return;
		}
		for (Device device : recipient.devices()) {
			deliveries.insert(messageId, device.deviceId(), due, expiresAt, now);
		}
		if (type.smsFallback() && recipient.devices()
			.stream()
			.noneMatch(device -> device.seenSince(now.minus(properties.deviceFreshFor())))) {
			deliveries.insert(messageId, null, due, expiresAt, now);
		}
		if (due.equals(now)) {
			trigger.afterCommit();
		}
	}

	/** Where the sender of the notice does not know better. */
	private static Duration timeToLive(NoticeType type) {
		return switch (type) {
			case JOIN_REQUESTED -> Duration.ofMinutes(2);
			case LEAVE_NOW, DRIVER_ARRIVING, DRIVER_HERE -> Duration.ofMinutes(10);
			case RIDES_TOMORROW, TRIPS_TOMORROW -> Duration.ofHours(5);
			case JOIN_PAY_NOW -> Duration.ofMinutes(2);
			case JOIN_ACCEPTED, JOIN_DECLINED, JOIN_EXPIRED, SEAT_NOT_PAID -> Duration.ofMinutes(30);
			case BOOKING_CONFIRMED, RIDE_CANCELLED, RIDE_NOT_OPERATED, SEAT_BOOKED, SEAT_CANCELLED,
					RIDE_NOT_OPERATED_DRIVER, ROUTE_ALERT_MATCHED, REPEAT_STARTED, REPEAT_DAYS_MISSED,
					REPEAT_PAUSED_NO_SHOWS, REPEAT_PAUSED_CHANGED, REPEAT_ENDED, REPEAT_SEAT_BOOKED, REPEAT_SEAT_ENDED,
					CHAT_FROM_DRIVER, CHAT_FROM_PASSENGER ->
				Duration.ofHours(24);
			case DRIVER_APPROVED, DRIVER_CHANGES_REQUESTED, DRIVER_REJECTED, DRIVER_SUSPENDED, DOCUMENT_REJECTED,
					DOCUMENT_EXPIRING, DOCUMENT_EXPIRED, CASH_PAUSED, CASH_RESTORED, SUPPORT_ANSWERED, SUPPORT_CLOSED,
					REWARD_MONEY, REWARD_FREE_JOURNEYS, CREDIT_FOR_RIDE, CREDIT_FOR_INVITATION, MONEY_BACK,
					MONEY_SENT ->
				Duration.ofDays(3);
		};
	}

}
