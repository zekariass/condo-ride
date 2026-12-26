package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.Reminders.FailingNotifier;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.Rides;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.Reminders.boardsIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Leave now" (API specification §3.15, technical design §16). A walk of 10 minutes means 15 before the pickup. */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class LeaveReminderTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideRunsStandIn runs;

	@Autowired
	BookingStore store;

	@Autowired
	Rides rides;

	@Autowired
	PlaceService places;

	@Autowired
	Notifier realNotifier;

	@Autowired
	ReminderProperties properties;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	Clock clock;

	@Autowired
	Scheduler scheduler;

	private BookingApi api;

	private OnTheWay way;

	private StoredMessages messages;

	private FailingNotifier notifier;

	private LeaveReminders reminders;

	private Passenger hana;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, runs);
		messages = new StoredMessages(db);
		notifier = new FailingNotifier(realNotifier);
		RideRuns outside = mock(RideRuns.class, call -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("in a transaction").isFalse();
			return call.getMethod().invoke(runs, call.getArguments());
		});
		reminders = new LeaveReminders(store, rides, outside, places, notifier, properties, tx, clock);
		hana = api.passenger();
	}

	/** Booked yesterday, for stop 1 to stop 4, which boards in this time. */
	private UUID booked(Passenger passenger, Published ride, Duration in) throws Exception {
		UUID booking = api.booked(passenger, ride, 1, 4, 1);
		db.execute("UPDATE booking.bookings SET confirmed_at = now() - interval '1 day' WHERE id = ?", booking);
		boardsIn(db, booking, in);
		return booking;
	}

	private static Duration minutes(int minutes) {
		return Duration.ofMinutes(minutes);
	}

	private long told(Passenger passenger) throws Exception {
		return messages.to(passenger.id()).stream().filter("LEAVE_NOW"::equals).count();
	}

	private boolean decided(UUID booking) {
		return db.fetchValue("SELECT leave_reminded_at FROM booking.bookings WHERE id = ?", booking) != null;
	}

	private ResultActions walk(Passenger passenger, UUID booking, String minutes) throws Exception {
		return api.send(passenger, put("/v1/bookings/" + booking + "/leave-reminder"),
				"{\"walkMinutes\":" + minutes + "}");
	}

	private void device(Passenger passenger) {
		db.execute("INSERT INTO identity.user_devices (id, user_id, device_id, platform, push_token, last_seen_at) "
				+ "VALUES (?, ?, ?, 'ANDROID', ?, now())", UUID.randomUUID(), passenger.id(), "device-" + passenger.id(),
				"ExponentPushToken[" + UUID.randomUUID() + "]");
	}

	private List<Instant> pushesUsefulUntil(Passenger passenger) {
		return db.resultQuery("SELECT d.expires_at FROM notification.deliveries d JOIN notification.messages m "
				+ "ON m.id = d.message_id WHERE m.user_id = ? AND m.type = 'LEAVE_NOW'", passenger.id())
			.fetch(0, Instant.class);
	}

	// ------------------------------------------------------------------------------------------------ the setting

	@Test
	void aNewBookingTakesTheWalkOfTheNewestOne() throws Exception {
		UUID first = api.booked(hana, way.today(4), 0, 1, 1);
		api.view(hana, first).andExpect(jsonPath("$.walkMinutes").value(10));
		walk(hana, first, "25").andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(first.toString()))
			.andExpect(jsonPath("$.walkMinutes").value(25));
		UUID second = api.booked(hana, way.today(4), 2, 3, 1);
		api.view(hana, second).andExpect(jsonPath("$.walkMinutes").value(25));
		walk(hana, second, "null").andExpect(status().isOk()).andExpect(jsonPath("$.walkMinutes").doesNotExist());
		api.cancel(hana, second, api.token(hana, second)).andExpect(status().isOk());
		UUID third = api.booked(hana, way.today(4), 2, 3, 1);
		api.view(hana, third).andExpect(jsonPath("$.walkMinutes").doesNotExist());
		api.view(hana, first).andExpect(jsonPath("$.walkMinutes").value(25));
	}

	@Test
	void whatCannotBeSet() throws Exception {
		UUID booking = api.booked(hana, way.today(4), 0, 4, 1);
		walk(hana, booking, "0").andExpect(status().isOk()).andExpect(jsonPath("$.walkMinutes").value(0));
		walk(hana, booking, "60").andExpect(status().isOk());
		for (String wrong : List.of("-1", "61", "2.5")) {
			walk(hana, booking, wrong).andExpect(status().is4xxClientError());
		}
		refused(walk(api.passenger(), booking, "5"), 404, "NOT_FOUND");
		api.cancel(hana, booking, api.token(hana, booking)).andExpect(status().isOk());
		refused(walk(hana, booking, "5"), 409, "INVALID_STATE");
		api.view(hana, booking).andExpect(jsonPath("$.walkMinutes").value(60));

		UUID waiting = api.booked(hana, way.underWay(4), 2, 4, 1);
		refused(walk(hana, waiting, "5"), 409, "INVALID_STATE");
	}

	// ------------------------------------------------------------------------------------------------ when

	@Test
	void byThePlanAndOnlyOnce() throws Exception {
		assertThat(scheduler.checkExists(JobKey.jobKey("leave-reminders", "booking"))).isTrue();
		device(hana);
		Published ride = way.today(4);
		UUID booking = booked(hana, ride, minutes(16));
		reminders.run();
		assertThat(told(hana)).isZero();
		assertThat(decided(booking)).isFalse();

		boardsIn(db, booking, minutes(14));
		reminders.run();
		reminders.run();
		assertThat(told(hana)).isEqualTo(1);
		assertThat(decided(booking)).isTrue();
		assertThat(messages.target(hana.id(), "LEAVE_NOW")).isEqualTo("BOOKING " + booking);
		assertThat(messages.params(hana.id(), "LEAVE_NOW")).contains("Stop 1");
		assertThat(pushesUsefulUntil(hana)).containsExactly(
				db.fetchOne("SELECT pickup_at FROM booking.bookings WHERE id = ?", booking).get(0, Instant.class));

		walk(hana, booking, "12").andExpect(status().isOk());
		reminders.run();
		assertThat(told(hana)).as("sent once, whatever changes").isEqualTo(1);
	}

	@Test
	void aLateVehicleMovesItAndAnEarlyOneToo() throws Exception {
		Published late = way.today(4);
		UUID booking = booked(hana, late, minutes(5));
		runs.start(late.id());
		runs.at(late.id(), 1, minutes(30));
		reminders.run();
		assertThat(told(hana)).isZero();
		assertThat(decided(booking)).isFalse();
		runs.at(late.id(), 1, minutes(14));
		reminders.run();
		assertThat(told(hana)).isEqualTo(1);

		Passenger sara = api.passenger();
		Published early = way.today(4);
		booked(sara, early, minutes(40));
		runs.start(early.id());
		runs.at(early.id(), 1, minutes(2));
		reminders.run();
		assertThat(told(sara)).as("nobody has missed it").isEqualTo(1);
	}

	@Test
	void aVehicleThatHasPassedNeedsNoReminder() throws Exception {
		Published ride = way.today(4);
		UUID booking = booked(hana, ride, minutes(5));
		runs.start(ride.id());
		runs.at(ride.id(), 2, minutes(5));
		reminders.run();
		assertThat(told(hana)).isZero();
		assertThat(decided(booking)).isTrue();
	}

	@Test
	void moreThanTenMinutesLateIsNotSentButDecided() throws Exception {
		Passenger sara = api.passenger();
		UUID tooLate = booked(hana, way.today(4), minutes(4));
		booked(sara, way.today(4), minutes(6));
		reminders.run();
		assertThat(told(hana)).isZero();
		assertThat(decided(tooLate)).isTrue();
		assertThat(told(sara)).isEqualTo(1);
	}

	@Test
	void whoBookedAfterwardsIsNotToldButMayAskForLater() throws Exception {
		UUID booking = booked(hana, way.today(4), minutes(14));
		db.execute("UPDATE booking.bookings SET confirmed_at = now() WHERE id = ?", booking);
		reminders.run();
		assertThat(told(hana)).isZero();
		assertThat(decided(booking)).isTrue();

		// A shorter way: there is still time.
		walk(hana, booking, "5").andExpect(status().isOk());
		reminders.run();
		assertThat(decided(booking)).isFalse();
		db.execute("UPDATE booking.bookings SET confirmed_at = now() - interval '5 minutes' WHERE id = ?", booking);
		boardsIn(db, booking, minutes(9));
		reminders.run();
		assertThat(told(hana)).isEqualTo(1);
	}

	@Test
	void withoutAWalkThereIsNone() throws Exception {
		UUID booking = booked(hana, way.today(4), minutes(14));
		walk(hana, booking, "null").andExpect(status().isOk());
		reminders.run();
		assertThat(told(hana)).isZero();
	}

	@Test
	void aRequestToJoinHearsOnlyWhatIsNew() throws Exception {
		Published ride = way.underWay(4);
		UUID near = api.booked(hana, ride, 2, 4, 1);
		reminders.run();
		assertThat(decided(near)).as("not booked yet").isFalse();
		way.accept(ride, near).andExpect(status().isOk());
		Passenger sara = api.passenger();
		UUID far = api.booked(sara, ride, 3, 4, 1);
		way.accept(ride, far).andExpect(status().isOk());
		runs.at(ride.id(), 1, minutes(1));
		reminders.run();
		assertThat(messages.to(hana.id())).as("told to go when the driver accepted").containsExactly("JOIN_ACCEPTED");
		assertThat(decided(near)).isTrue();
		assertThat(decided(far)).isFalse();
	}

	// ------------------------------------------------------------------------------------------------ cancelled, off

	@Test
	void whatIsCancelledGetsNone() throws Exception {
		UUID booking = booked(hana, way.today(4), minutes(16));
		api.cancel(hana, booking, api.token(hana, booking)).andExpect(status().isOk());
		boardsIn(db, booking, minutes(14));

		// The ride is cancelled, and its bookings are about to be.
		Passenger sara = api.passenger();
		Published ride = way.today(4);
		booked(sara, ride, minutes(14));
		db.execute("UPDATE ride.rides SET status = 'CANCELLED', cancel_reason = 'Test', cancelled_at = now() WHERE id = ?", ride.id());
		reminders.run();
		assertThat(told(hana)).isZero();
		assertThat(told(sara)).isZero();
	}

	@Test
	void turnedOffItIsOnlyInTheInbox() throws Exception {
		device(hana);
		db.execute("INSERT INTO notification.preferences (user_id, category, enabled) VALUES (?, 'REMINDER', false)",
				hana.id());
		booked(hana, way.today(4), minutes(14));
		reminders.run();
		assertThat(told(hana)).isEqualTo(1);
		assertThat(pushesUsefulUntil(hana)).isEmpty();
	}

	// ------------------------------------------------------------------------------------------------ several, failures

	@Test
	void oneThatFailsStopsNoOtherAndIsTriedAgain() throws Exception {
		Passenger sara = api.passenger();
		UUID failing = booked(hana, way.today(4), minutes(13));
		booked(sara, way.today(4), minutes(14));
		notifier.failing.add(hana.id());
		reminders.run();
		assertThat(told(sara)).isEqualTo(1);
		assertThat(told(hana)).as("rolled back together").isZero();
		assertThat(decided(failing)).isFalse();
		notifier.failing.clear();
		reminders.run();
		assertThat(told(hana)).isEqualTo(1);
		assertThat(told(sara)).isEqualTo(1);
	}

	@Test
	void twoRoundsAtOnceTellManyPeopleOnce() throws Exception {
		UUID booking = booked(hana, way.today(4), minutes(13));
		int others = LeaveReminders.PAGE + 20;
		Reminders.copies(db, booking, others);
		List<UUID> people = new ArrayList<>(
				db.resultQuery("SELECT booker_user_id FROM booking.bookings WHERE ride_id = "
						+ "(SELECT ride_id FROM booking.bookings WHERE id = ?)", booking)
					.fetch(0, UUID.class));
		assertThat(people).hasSize(others + 1);
		together(Collections.nCopies(2, () -> {
			reminders.run();
			return null;
		}));
		assertThat(db.resultQuery("SELECT count(*)::int, count(DISTINCT m.user_id)::int FROM notification.messages m "
				+ "JOIN booking.bookings b ON b.booker_user_id = m.user_id WHERE m.type = 'LEAVE_NOW' AND b.ride_id = "
				+ "(SELECT ride_id FROM booking.bookings WHERE id = ?)", booking).fetchOne().intoList())
			.isEqualTo(List.of(others + 1, others + 1));
	}

}
