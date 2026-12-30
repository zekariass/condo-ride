package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Date;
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
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.Rides;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.ride.application.PublishedRides.morning;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What passengers hear in the evening about the next day (API specification §3.15). */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class TomorrowRidesTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	BookingStore store;

	@Autowired
	Rides rides;

	@Autowired
	PlaceService places;

	@Autowired
	Notifier realNotifier;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	Scheduler scheduler;

	private BookingApi api;

	private StoredMessages messages;

	private FailingNotifier notifier;

	private Passenger hana;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		messages = new StoredMessages(db);
		notifier = new FailingNotifier(realNotifier);
		hana = api.passenger();
	}

	private void runAt(String time) {
		Instant now = RideFixtures.addis(RideFixtures.today(), time);
		new TomorrowRides(store, rides, places, notifier, tx, Clock.fixed(now, ZoneOffset.UTC)).run();
	}

	private List<String> told(Passenger passenger) throws Exception {
		return messages.to(passenger.id()).stream().filter("RIDES_TOMORROW"::equals).toList();
	}

	private void pickup(UUID booking, Instant at) {
		db.execute("UPDATE booking.bookings SET pickup_at = ?::timestamptz, dropoff_at = ?::timestamptz WHERE id = ?",
				at.toString(), at.plusSeconds(600).toString(), booking);
	}

	@Test
	void runsAtSevenInTheEveningInAddisAbaba() throws Exception {
		// A trigger never fires before it was made: the day has to be ahead.
		Instant noon = RideFixtures.addis(RideFixtures.today().plusDays(1), "12:00");
		for (String group : List.of("booking", "ride")) {
			assertThat(scheduler.getTrigger(TriggerKey.triggerKey("tomorrow-reminders", group))
				.getFireTimeAfter(Date.from(noon)).toInstant()).isEqualTo(noon.plus(Duration.ofHours(7)));
			assertThat(scheduler.getJobDetail(org.quartz.JobKey.jobKey("tomorrow-reminders", group)).requestsRecovery())
				.isTrue();
		}
	}

	@Test
	void oneBookingOpensItself() throws Exception {
		UUID booking = api.booked(hana, api.rides.publish(morning(1), 4), 1, 3, 1);
		api.booked(hana, api.rides.publish(morning(2), 4), 1, 3, 1);
		runAt("19:00");
		runAt("19:01");
		assertThat(told(hana)).hasSize(1);
		assertThat(messages.target(hana.id(), "RIDES_TOMORROW")).isEqualTo("BOOKING " + booking);
		assertThat(messages.params(hana.id(), "RIDES_TOMORROW")).contains("Stop 1", "Stop 3", "\"count\": 1");
	}

	@Test
	void severalAreOneMessageWithoutATarget() throws Exception {
		api.booked(hana, api.rides.publish(morning(1).plusSeconds(36_000), 4), 0, 4, 1);
		api.booked(hana, api.rides.publish(morning(1), 4), 1, 3, 1);
		runAt("19:00");
		assertThat(told(hana)).hasSize(1);
		assertThat(messages.target(hana.id(), "RIDES_TOMORROW")).isNull();
		assertThat(messages.params(hana.id(), "RIDES_TOMORROW")).as("the first one").contains("Stop 1", "\"count\": 2");
	}

	@Test
	void theDayIsTheOneInAddisAbaba() throws Exception {
		Passenger sara = api.passenger();
		Passenger abebe = api.passenger();
		Published ride = api.rides.publish(morning(1), 4);
		pickup(api.booked(hana, ride, 0, 4, 1), RideFixtures.addis(RideFixtures.today().plusDays(1), "00:00"));
		pickup(api.booked(sara, ride, 0, 4, 1), RideFixtures.addis(RideFixtures.today().plusDays(2), "00:00"));
		pickup(api.booked(abebe, ride, 0, 4, 1), RideFixtures.addis(RideFixtures.today(), "23:59"));
		runAt("19:00");
		assertThat(told(hana)).hasSize(1);
		assertThat(told(sara)).isEmpty();
		assertThat(told(abebe)).isEmpty();
	}

	@Test
	void lateInTheEveningStillButNotTheNextDay() throws Exception {
		api.booked(hana, api.rides.publish(morning(1), 4), 0, 4, 1);
		runAt("00:10");
		runAt("06:00");
		runAt("18:30");
		assertThat(told(hana)).as("for another day, or too early").isEmpty();
		runAt("23:30");
		assertThat(told(hana)).hasSize(1);
		Passenger sara = api.passenger();
		api.booked(sara, api.rides.publish(morning(1), 4), 0, 4, 1);
		runAt("23:40");
		assertThat(told(sara)).as("a second round tells only whom the first did not").hasSize(1);
		assertThat(told(hana)).hasSize(1);
	}

	@Test
	void whatIsCancelledDoesNotCount() throws Exception {
		UUID booking = api.booked(hana, api.rides.publish(morning(1), 4), 0, 4, 1);
		api.cancel(hana, booking, api.token(hana, booking)).andExpect(status().isOk());
		Passenger sara = api.passenger();
		Published ride = api.rides.publish(morning(1), 4);
		api.booked(sara, ride, 0, 4, 1);
		db.execute("UPDATE ride.rides SET status = 'CANCELLED', cancel_reason = 'Test', cancelled_at = now() WHERE id = ?", ride.id());
		runAt("19:00");
		assertThat(told(hana)).isEmpty();
		assertThat(told(sara)).as("the booking follows in a moment").isEmpty();
	}

	@Test
	void oneThatFailsStopsNoOther() throws Exception {
		Passenger sara = api.passenger();
		Published ride = api.rides.publish(morning(1), 4);
		api.booked(hana, ride, 0, 4, 1);
		api.booked(sara, ride, 0, 4, 1);
		notifier.failing.add(hana.id());
		runAt("19:00");
		assertThat(told(hana)).isEmpty();
		assertThat(told(sara)).hasSize(1);
		notifier.failing.clear();
		runAt("19:05");
		assertThat(told(hana)).hasSize(1);
		assertThat(told(sara)).hasSize(1);
	}

	@Test
	void twoRoundsAtOnceTellManyPeopleOnce() throws Exception {
		Published ride = api.rides.publish(morning(1), 4);
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		int others = TomorrowRides.PAGE + 20;
		Reminders.copies(db, booking, others);
		together(Collections.nCopies(2, () -> {
			runAt("19:00");
			return null;
		}));
		assertThat(db.resultQuery("SELECT count(*)::int, count(DISTINCT m.user_id)::int FROM notification.messages m "
				+ "JOIN booking.bookings b ON b.booker_user_id = m.user_id WHERE m.type = 'RIDES_TOMORROW' AND b.ride_id = ?",
				ride.id()).fetchOne().intoList()).isEqualTo(List.of(others + 1, others + 1));
	}

}
