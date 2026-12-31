package com.condoride.api.notification.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import com.condoride.api.IntegrationTest;
import com.condoride.api.TestNumbers;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Code;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.PushSender.Push;
import com.condoride.api.notification.application.PushSender.Result;
import com.condoride.api.notification.application.SmsSender.SmsNotSentException;
import com.condoride.api.notification.infrastructure.DeliveryStore;
import com.condoride.api.notification.infrastructure.MessageStore;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.ratelimit.RateLimiter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** From the notice to the phone, with a clock and providers that the test controls. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class MessageDeliveryTests {

	/** 12:00 in Addis Ababa. */
	private static final Instant NOON = Instant.parse("2031-01-06T09:00:00Z");

	@Autowired
	DSLContext db;

	@Autowired
	MessageStore messages;

	@Autowired
	DeliveryStore deliveries;

	@Autowired
	Recipients recipients;

	@Autowired
	MessageSettings settings;

	@Autowired
	NoticeTexts texts;

	@Autowired
	NoticeJson json;

	@Autowired
	QuietHours quietHours;

	@Autowired
	RateLimiter rateLimiter;

	@Autowired
	TransactionTemplate tx;

	private final TestClock clock = new TestClock();

	private final Phones phones = new Phones();

	private final SimpleMeterRegistry numbers = new SimpleMeterRegistry();

	private MessageDelivery delivery;

	private StoredNotifier notifier;

	private UUID user;

	private String phone;

	@BeforeEach
	void setUp() {
		db.execute("UPDATE notification.deliveries SET status = 'EXPIRED' WHERE status = 'PENDING'");
		clock.now = NOON;
		delivery = delivery(TimesTest.properties());
		notifier = new StoredNotifier(messages, deliveries, recipients, settings, json, quietHours,
				new DeliveryTrigger(delivery, new SimpleAsyncTaskExecutor(), TimesTest.properties()),
				TimesTest.properties(), clock);
		user = user();
		phone = db.resultQuery("SELECT phone_e164 FROM identity.users WHERE id = ?", user).fetchOne(0, String.class);
	}

	private MessageDelivery delivery(NotificationProperties properties) {
		return new MessageDelivery(deliveries, recipients, settings, texts, json, quietHours, phones, phones, rateLimiter,
				properties, tx, clock, new Tally(numbers));
	}

	private UUID user() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164, preferred_language, time_display) "
				+ "VALUES (?, ?, 'en', 'INTERNATIONAL')", id,
				"+2519" + TestNumbers.next());
		return id;
	}

	private String device(UUID owner, Duration seenAgo) {
		String token = "ExponentPushToken[" + UUID.randomUUID() + "]";
		db.execute("INSERT INTO identity.user_devices (id, user_id, device_id, platform, push_token, last_seen_at) "
				+ "VALUES (?, ?, ?, 'ANDROID', ?, ?::timestamptz)", UUID.randomUUID(), owner, "device-" + UUID.randomUUID(),
				token, clock.now.minus(seenAgo).toString());
		return token;
	}

	private Notice notice(NoticeType type, UUID to, Instant usefulUntil, Instant urgentAt) {
		UUID booking = UUID.randomUUID();
		return new Notice(type, to,
				Map.of("from", new Name("Jemo 1", "ጀሞ 1"), "to", new Name("Bole", "ቦሌ"), "at", new At(NOON), "count",
						new Count(1), "code", new Code("K7P2QX"), "document", new Notice.Word("LIBRE")),
				new Target(TargetKind.BOOKING, booking, Map.of()), booking + ":" + to, usefulUntil, urgentAt);
	}

	private void send(Notice notice) {
		tx.executeWithoutResult(status -> notifier.send(notice));
	}

	private void send(NoticeType type) {
		send(notice(type, user, null, null));
	}

	/** {@code PUSH SENT}, {@code SMS FAILED DAILY_LIMIT}: in the order they were planned. */
	private List<String> outcomes(UUID to) {
		return db.resultQuery("SELECT d.channel || ' ' || d.status || coalesce(' ' || d.error_code, '') "
				+ "FROM notification.deliveries d JOIN notification.messages m ON m.id = d.message_id "
				+ "WHERE m.user_id = ? ORDER BY d.created_at, d.id", to).fetch(0, String.class);
	}

	private int stored(UUID to) {
		return db.fetch("SELECT 1 FROM notification.messages WHERE user_id = ?", to).size();
	}

	// ------------------------------------------------------------------------------------------------ push

	@Test
	void aPushGoesToEveryDeviceAndSaysNothingPrivate(CapturedOutput output) {
		String first = device(user, Duration.ofHours(1));
		String second = device(user, Duration.ofDays(30));
		send(NoticeType.BOOKING_CONFIRMED);
		assertThat(phones.pushes).as("nothing is sent in the transaction").isEmpty();
		delivery.run();
		assertThat(phones.to(first)).hasSize(1);
		assertThat(phones.to(second)).hasSize(1);
		assertThat(phones.texts).isEmpty();
		assertThat(outcomes(user)).containsExactly("PUSH SENT", "PUSH SENT");
		Push push = phones.to(first).getFirst();
		assertThat(push.title() + push.body()).doesNotContain("Jemo", "Bole", "K7P2QX", "12:00");
		assertThat(push.data()).containsEntry("type", "BOOKING_CONFIRMED")
			.containsEntry("messageId", push.messageId().toString())
			.containsOnlyKeys("type", "messageId", "target");
		assertThat(push.timeToLive()).isEqualTo(Duration.ofHours(24));

		delivery.run();
		assertThat(phones.to(first)).as("once").hasSize(1);
		assertThat(output).doesNotContain(first, phone, push.body());
	}

	/** The app creates these channels; Android shows nothing that comes on another one. */
	@Test
	void everyCategoryHasItsAndroidChannel() {
		String token = device(user, Duration.ZERO);
		for (NoticeType type : List.of(NoticeType.BOOKING_CONFIRMED, NoticeType.SEAT_BOOKED,
				NoticeType.ROUTE_ALERT_MATCHED, NoticeType.DOCUMENT_EXPIRED)) {
			send(type);
			clock.now = clock.now.plusSeconds(1);
			delivery.run();
		}
		assertThat(phones.to(token)).extracting(Push::channelId).containsExactly("trips", "trips", "alerts", "default");
		assertThat(MessageDelivery.channel(NoticeCategory.REMINDER)).isEqualTo("trips");
		assertThat(MessageDelivery.channel(NoticeCategory.NEWS)).isEqualTo("default");
	}

	@Test
	void theSameKeyIsStoredAndSentOnce() {
		String token = device(user, Duration.ZERO);
		Notice notice = notice(NoticeType.SEAT_BOOKED, user, null, null);
		send(notice);
		send(notice);
		delivery.run();
		assertThat(stored(user)).isEqualTo(1);
		assertThat(outcomes(user)).containsExactly("PUSH SENT");
		assertThat(phones.to(token)).hasSize(1);
	}

	@Test
	void whatIsRolledBackIsNeverSent() {
		String token = device(user, Duration.ZERO);
		tx.executeWithoutResult(status -> {
			notifier.send(notice(NoticeType.SEAT_BOOKED, user, null, null));
			status.setRollbackOnly();
		});
		delivery.run();
		assertThat(phones.to(token)).isEmpty();
	}

	@Test
	void severalInstancesSendEachMessageOnce() throws Exception {
		List<UUID> users = new ArrayList<>();
		for (int i = 0; i < 250; i++) {
			UUID to = user();
			users.add(to);
			if (i < 230) {
				device(to, Duration.ZERO);
			}
			send(notice(NoticeType.RIDE_CANCELLED, to, null, null));
		}
		phones.takes = Duration.ofMillis(20);
		List<Thread> instances = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			instances.add(Thread.ofVirtual().start(() -> delivery(TimesTest.properties()).run()));
		}
		for (Thread instance : instances) {
			instance.join();
		}
		assertThat(phones.pushes.stream().filter(push -> users.contains(push.userId())).map(Push::userId)).hasSize(230)
			.doesNotHaveDuplicates();
		assertThat(phones.texts).hasSize(20);
		assertThat(users).allSatisfy(to -> assertThat(outcomes(to)).singleElement().asString().endsWith("SENT"));
	}

	@Test
	void triesAgainWithGrowingPausesAndThenGivesUp() {
		String token = device(user, Duration.ZERO);
		phones.answers.put(token, push -> Result.failed("HTTP_503"));
		send(NoticeType.SEAT_BOOKED);
		for (Duration pause : List.of(Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofMinutes(2),
				Duration.ofMinutes(10))) {
			int before = phones.to(token).size();
			delivery.run();
			clock.now = clock.now.plus(pause).minusSeconds(1);
			delivery.run();
			assertThat(phones.to(token)).as("waits " + pause).hasSize(before + 1);
			clock.now = clock.now.plusSeconds(1);
		}
		delivery.run();
		clock.now = clock.now.plus(Duration.ofHours(1));
		delivery.run();
		assertThat(phones.to(token)).hasSize(5);
		assertThat(outcomes(user)).as("no SMS for this type").containsExactly("PUSH FAILED HTTP_503");
	}

	@Test
	void aPushThatComesTooLateIsNotSent() {
		String token = device(user, Duration.ZERO);
		send(notice(NoticeType.JOIN_REQUESTED, user, clock.now.plusSeconds(90), null));
		send(notice(NoticeType.JOIN_REQUESTED, user, clock.now, null));
		clock.now = clock.now.plusSeconds(90);
		delivery.run();
		assertThat(phones.to(token)).isEmpty();
		assertThat(outcomes(user)).as("the second was useless from the start").containsExactly("PUSH EXPIRED");
		assertThat(stored(user)).as("both are in the inbox").isEqualTo(2);
	}

	/** Another instance died after claiming: the outcome is unknown, so it is sent again once the lease is over. */
	@Test
	void takesOverWhatAnotherInstanceLeft() {
		String token = device(user, Duration.ZERO);
		send(NoticeType.RIDE_CANCELLED);
		phones.answers.put(token, push -> {
			throw new OutOfMemoryError("the instance dies");
		});
		assertThatThrownBy(delivery::run).isInstanceOf(OutOfMemoryError.class);
		phones.answers.clear();
		delivery.run();
		assertThat(phones.to(token)).hasSize(1);
		clock.now = clock.now.plus(Duration.ofMinutes(2));
		delivery.run();
		assertThat(phones.to(token)).hasSize(2);
		assertThat(outcomes(user)).containsExactly("PUSH SENT");
	}

	@Test
	void aTokenThatIsGoneIsForgotten() {
		String gone = device(user, Duration.ZERO);
		phones.answers.put(gone, push -> Result.unregistered());
		send(NoticeType.SEAT_BOOKED);
		delivery.run();
		assertThat(recipients.find(user).orElseThrow().devices()).isEmpty();
		assertThat(outcomes(user)).containsExactly("PUSH FAILED UNREGISTERED");
	}

	@Test
	void receiptsSayWhatFailedLater() {
		String token = device(user, Duration.ofMinutes(5));
		phones.answers.put(token, push -> Result.sent("ticket-" + push.messageId()));
		send(NoticeType.RIDE_CANCELLED);
		delivery.run();
		delivery.readReceipts();
		assertThat(phones.askedFor).as("too early").isEmpty();
		clock.now = clock.now.plus(Duration.ofMinutes(15));
		delivery.readReceipts();
		assertThat(phones.askedFor).as("not known yet").hasSize(1);
		assertThat(outcomes(user)).containsExactly("PUSH SENT");

		phones.receipts.put(phones.askedFor.getFirst(), Result.unregistered());
		delivery.readReceipts();
		assertThat(outcomes(user)).containsExactly("PUSH FAILED UNREGISTERED", "SMS PENDING");
		assertThat(recipients.find(user).orElseThrow().devices()).isEmpty();
		phones.askedFor.clear();
		delivery.readReceipts();
		assertThat(phones.askedFor).as("read once").isEmpty();
	}

	/** The phone may have registered a new token since. */
	@Test
	void aLateReceiptDoesNotTakeTheTokenOfADeviceSeenSince() {
		String token = device(user, Duration.ofMinutes(5));
		phones.answers.put(token, push -> Result.sent("ticket-" + push.messageId()));
		send(NoticeType.SEAT_BOOKED);
		delivery.run();
		clock.now = clock.now.plus(Duration.ofMinutes(20));
		db.execute("UPDATE identity.user_devices SET last_seen_at = ?::timestamptz WHERE user_id = ?",
				clock.now.minusSeconds(60).toString(), user);
		phones.receipts.put("ticket-" + phones.to(token).getFirst().messageId(), Result.unregistered());
		delivery.readReceipts();
		assertThat(recipients.find(user).orElseThrow().devices()).hasSize(1);
	}

	@Test
	void anAccountThatIsClosedGetsNothing() {
		device(user, Duration.ZERO);
		send(NoticeType.RIDE_CANCELLED);
		db.execute("UPDATE identity.users SET status = 'SUSPENDED' WHERE id = ?", user);
		delivery.run();
		send(NoticeType.RIDE_CANCELLED);
		delivery.run();
		assertThat(phones.pushes).noneMatch(push -> push.userId().equals(user));
		assertThat(phones.texts).isEmpty();
		assertThat(outcomes(user)).containsExactly("PUSH FAILED NO_TOKEN");
	}

	// ------------------------------------------------------------------------------------------------ SMS

	@Test
	void withoutADeviceOnlyCriticalMessagesGoOutBySms() {
		for (NoticeType type : NoticeType.values()) {
			UUID to = user();
			send(notice(type, to, null, null));
			delivery.run();
			assertThat(outcomes(to)).as(type.name()).isEqualTo(type.smsFallback() ? List.of("SMS SENT") : List.of());
		}
		assertThat(phones.texts).hasSize(7)
			.contains("Condo Ride: seat booked. Jemo 1, Mon 6 Jan, 12:00. Booking code K7P2QX.");
		assertThat(db.resultQuery("SELECT sum(sms_segments)::int FROM notification.deliveries WHERE sent_at = "
				+ "?::timestamptz AND channel = 'SMS'", clock.now.toString()).fetchOne(0, int.class)).isPositive();
	}

	@Test
	void aDeviceNotSeenForAWeekIsNoReasonToSaveAnSms() {
		String old = device(user, Duration.ofDays(8));
		send(NoticeType.RIDE_CANCELLED);
		delivery.run();
		assertThat(phones.to(old)).hasSize(1);
		assertThat(phones.texts).hasSize(1);
	}

	@Test
	void anSmsFollowsOnceEveryPushHasFailed() {
		String first = device(user, Duration.ZERO);
		String second = device(user, Duration.ZERO);
		phones.answers.put(first, push -> Result.rejected("TOO_BIG"));
		phones.answers.put(second, push -> Result.failed("UNREACHABLE"));
		send(NoticeType.JOIN_ACCEPTED);
		delivery.run();
		assertThat(outcomes(user)).as("one may still arrive")
			.containsExactlyInAnyOrder("PUSH FAILED TOO_BIG", "PUSH PENDING UNREACHABLE");
		phones.answers.put(second, push -> Result.unregistered());
		clock.now = clock.now.plusSeconds(10);
		delivery.run();
		assertThat(phones.texts).hasSize(1);
		assertThat(outcomes(user)).hasSize(3).endsWith("SMS SENT");
	}

	@Test
	void anSmsThatFailsIsTriedAgainOnlyIfItHelps() {
		phones.smsTrouble = new SmsNotSentException("HTTP_500", true);
		send(NoticeType.RIDE_CANCELLED);
		delivery.run();
		assertThat(outcomes(user)).containsExactly("SMS PENDING HTTP_500");
		phones.smsTrouble = new SmsNotSentException("BLOCKED", false);
		clock.now = clock.now.plusSeconds(10);
		delivery.run();
		assertThat(outcomes(user)).containsExactly("SMS FAILED BLOCKED");
		assertThat(numbers.get(SmsSender.TALLY).tags("kind", "message", "outcome", "failed").counter().count()).isEqualTo(2);
	}

	@Test
	void atMostFiveSmsADayAndOneRouteAlert() {
		send(NoticeType.ROUTE_ALERT_MATCHED);
		send(NoticeType.ROUTE_ALERT_MATCHED);
		delivery.run();
		assertThat(outcomes(user)).containsExactlyInAnyOrder("SMS SENT", "SMS FAILED DAILY_LIMIT");
		for (int i = 0; i < 5; i++) {
			send(NoticeType.RIDE_CANCELLED);
		}
		delivery.run();
		assertThat(phones.texts).hasSize(5);
		clock.now = NOON.plus(Duration.ofHours(12));
		send(NoticeType.RIDE_CANCELLED);
		delivery.run();
		assertThat(phones.texts).as("after midnight in Addis Ababa").hasSize(6);
	}

	@Test
	void theCeilingOfThePlatformMakesTheRestWait() {
		NotificationProperties usual = TimesTest.properties();
		MessageDelivery limited = delivery(new NotificationProperties(false, usual.lease(), usual.retryAfter(),
				usual.deviceFreshFor(), usual.quietFrom(), usual.quietUntil(), usual.urgentBefore(), 5, 1,
				new RateLimiter.Limit(1, Duration.ofHours(1)), usual.receiptAfter(), usual.receiptUntil(),
				usual.retention()));
		send(NoticeType.RIDE_CANCELLED);
		send(NoticeType.RIDE_CANCELLED);
		limited.run();
		assertThat(phones.texts).hasSize(1);
		assertThat(outcomes(user)).containsExactlyInAnyOrder("SMS SENT", "SMS PENDING");
		clock.now = clock.now.plus(Duration.ofHours(1));
		delivery.run();
		assertThat(phones.texts).hasSize(2);
	}

	// ------------------------------------------------------------------------------------------------ choices, nights

	@Test
	void whatIsTurnedOffStaysInTheInbox() {
		String token = device(user, Duration.ZERO);
		send(NoticeType.ROUTE_ALERT_MATCHED);
		settings.update(user, new MessageSettings.SettingsChange(false, null, null));
		send(NoticeType.ROUTE_ALERT_MATCHED);
		send(NoticeType.RIDE_CANCELLED);
		delivery.run();
		assertThat(phones.to(token)).extracting(push -> push.data().get("type")).containsExactly("RIDE_CANCELLED");
		assertThat(stored(user)).isEqualTo(3);
		assertThat(outcomes(user)).containsExactlyInAnyOrder("PUSH FAILED TURNED_OFF", "PUSH SENT");
	}

	@Test
	void routeAlertsWaitForTheMorning() {
		String token = device(user, Duration.ZERO);
		clock.now = Instant.parse("2031-01-06T20:00:00Z");
		send(notice(NoticeType.ROUTE_ALERT_MATCHED, user, null, Instant.parse("2031-01-07T06:00:00Z")));
		delivery.run();
		assertThat(phones.to(token)).isEmpty();
		send(notice(NoticeType.ROUTE_ALERT_MATCHED, user, null, Instant.parse("2031-01-07T04:00:00Z")));
		send(NoticeType.RIDE_CANCELLED);
		delivery.run();
		assertThat(phones.to(token)).as("an early ride and a cancellation").hasSize(2);
		clock.now = Instant.parse("2031-01-07T02:30:00Z");
		delivery.run();
		assertThat(phones.to(token)).hasSize(3);
	}

	@Test
	void aReminderToLeaveGoesOutAtNight() {
		String token = device(user, Duration.ZERO);
		clock.now = Instant.parse("2031-01-07T02:00:00Z");
		send(notice(NoticeType.LEAVE_NOW, user, clock.now.plusSeconds(900), clock.now.plusSeconds(900)));
		delivery.run();
		assertThat(phones.to(token)).as("05:00 in Addis Ababa").hasSize(1);
	}

	@Test
	void withoutATargetThePushStillSaysItsType() {
		String token = device(user, Duration.ZERO);
		send(new Notice(NoticeType.RIDES_TOMORROW, user,
				Map.of("from", new Name("Jemo 1", "ጀሞ 1"), "to", new Name("Bole", "ቦሌ"), "at", new At(NOON), "count",
						new Count(2)),
				null, "several:" + user, null, null));
		delivery.run();
		Push push = phones.to(token).getFirst();
		assertThat(push.data()).containsEntry("type", "RIDES_TOMORROW").containsKey("messageId").doesNotContainKey("target");
	}

	@Test
	void whatWasMeantForTheEveningDoesNotWakeAnybody() {
		String token = device(user, Duration.ZERO);
		clock.now = Instant.parse("2031-01-06T18:29:00Z");
		send(NoticeType.ROUTE_ALERT_MATCHED);
		clock.now = Instant.parse("2031-01-06T20:00:00Z");
		delivery.run();
		assertThat(phones.to(token)).isEmpty();
		clock.now = Instant.parse("2031-01-07T02:30:00Z");
		delivery.run();
		assertThat(phones.to(token)).hasSize(1);
	}

	// ------------------------------------------------------------------------------------------------ at once, purge

	@Test
	void sendsRightAfterTheCommit() throws Exception {
		String token = device(user, Duration.ZERO);
		NotificationProperties usual = TimesTest.properties();
		List<Thread> rounds = new CopyOnWriteArrayList<>();
		NotificationProperties atOnce = new NotificationProperties(true, usual.lease(), usual.retryAfter(),
				usual.deviceFreshFor(), usual.quietFrom(), usual.quietUntil(), usual.urgentBefore(), 5, 1,
				usual.smsPlatform(), usual.receiptAfter(), usual.receiptUntil(), usual.retention());
		notifier = new StoredNotifier(messages, deliveries, recipients, settings, json, quietHours,
				new DeliveryTrigger(delivery, round -> rounds.add(Thread.ofVirtual().start(round)), atOnce), atOnce, clock);
		phones.takes = Duration.ofMillis(100);
		send(NoticeType.SEAT_BOOKED);
		send(NoticeType.SEAT_BOOKED);
		send(NoticeType.SEAT_BOOKED);
		for (Thread round : rounds) {
			round.join();
		}
		assertThat(phones.to(token)).hasSize(3);
	}

	@Test
	void messagesAreKeptForAYear() {
		send(NoticeType.RIDE_CANCELLED);
		clock.now = NOON.plus(Duration.ofDays(1));
		send(NoticeType.RIDE_CANCELLED);
		clock.now = NOON.plus(Duration.ofDays(365)).plusSeconds(1);
		new MessagePurgeJob(messages, TimesTest.properties(), clock).execute(null);
		assertThat(stored(user)).isEqualTo(1);
		assertThat(outcomes(user)).as("with their deliveries").hasSize(1);
	}

	// ------------------------------------------------------------------------------------------------ stand-ins

	private static final class TestClock extends Clock {

		private volatile Instant now = NOON;

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

	}

	/** Both providers. */
	private static final class Phones implements PushSender, SmsSender {

		final List<Push> pushes = new CopyOnWriteArrayList<>();

		final List<String> texts = new CopyOnWriteArrayList<>();

		final List<String> askedFor = new CopyOnWriteArrayList<>();

		/** By token; otherwise the push is sent. */
		final Map<String, Function<Push, Result>> answers = new ConcurrentHashMap<>();

		final Map<String, Result> receipts = new HashMap<>();

		volatile SmsNotSentException smsTrouble;

		volatile Duration takes = Duration.ZERO;

		List<Push> to(String token) {
			return pushes.stream().filter(push -> push.token().equals(token)).toList();
		}

		@Override
		public List<Result> send(List<Push> batch) {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("sending in a transaction")
				.isFalse();
			assertThat(batch).hasSizeLessThanOrEqualTo(MAX_BATCH);
			pushes.addAll(batch);
			pause();
			return batch.stream()
				.map(push -> answers.getOrDefault(push.token(), any -> Result.sent(null)).apply(push))
				.toList();
		}

		@Override
		public Map<String, Result> receipts(Collection<String> refs) {
			askedFor.addAll(refs);
			Map<String, Result> known = new HashMap<>(receipts);
			known.keySet().retainAll(refs);
			return known;
		}

		@Override
		public void sendOtp(String phoneE164, String code, Duration validFor, String language) {
			throw new UnsupportedOperationException();
		}

		@Override
		public String sendText(String phoneE164, String text) {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("sending in a transaction")
				.isFalse();
			pause();
			if (smsTrouble != null) {
				throw smsTrouble;
			}
			texts.add(text);
			return null;
		}

		private void pause() {
			try {
				Thread.sleep(takes);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
		}

	}

}
