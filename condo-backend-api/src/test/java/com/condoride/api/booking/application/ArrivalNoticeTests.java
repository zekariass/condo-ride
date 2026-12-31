package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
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
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.Reminders.boardsIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** "Your driver is arriving" (API specification §3.13, technical design §16). When exactly: {@link ArrivalTimeTest}. */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class ArrivalNoticeTests {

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
	ArrivalProperties properties;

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

	private ArrivalNotices notices;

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
		notices = new ArrivalNotices(store, rides, outside, places, notifier, properties, tx, clock);
		hana = api.passenger();
	}

	/** Booked yesterday, for stop 1 to stop 4, on a ride that has left; by the plan it boards in this time. */
	private UUID booked(Passenger passenger, Published ride, Duration in) throws Exception {
		UUID booking = api.booked(passenger, ride, 1, 4, 1);
		db.execute("UPDATE booking.bookings SET confirmed_at = now() - interval '1 day' WHERE id = ?", booking);
		boardsIn(db, booking, in);
		runs.start(ride.id());
		return booking;
	}

	private static Duration minutes(int minutes) {
		return Duration.ofMinutes(minutes);
	}

	private List<String> told(Passenger passenger) throws Exception {
		return messages.to(passenger.id()).stream().filter(type -> type.startsWith("DRIVER_")).toList();
	}

	private boolean decided(UUID booking) {
		return db.fetchValue("SELECT arrival_told_at FROM booking.bookings WHERE id = ?", booking) != null;
	}

	private void arrives(Published ride, int stop) {
		tx.executeWithoutResult(status -> runs.arrived(ride.id(), stop, clock.instant()));
	}

	@Test
	void onceWhenTheVehicleIsNear() throws Exception {
		assertThat(scheduler.checkExists(JobKey.jobKey("arrival-notices", "booking"))).isTrue();
		Published ride = way.today(4);
		UUID booking = booked(hana, ride, minutes(5));
		notices.run();
		assertThat(told(hana)).as("nobody knows where it is").isEmpty();
		runs.at(ride.id(), 1, minutes(4));
		notices.run();
		assertThat(told(hana)).isEmpty();
		runs.at(ride.id(), 1, minutes(2));
		runs.silent(ride.id());
		notices.run();
		assertThat(told(hana)).as("not heard of for a while").isEmpty();
		assertThat(decided(booking)).isFalse();

		runs.at(ride.id(), 1, minutes(2));
		notices.run();
		notices.run();
		arrives(ride, 1);
		notices.run();
		assertThat(told(hana)).containsExactly("DRIVER_ARRIVING");
		assertThat(decided(booking)).isTrue();
		assertThat(messages.target(hana.id(), "DRIVER_ARRIVING")).isEqualTo("BOOKING " + booking);
		assertThat(messages.params(hana.id(), "DRIVER_ARRIVING")).contains("Stop 1");
	}

	@Test
	void theDriverSaysSoFirst() throws Exception {
		Published ride = way.today(4);
		booked(hana, ride, minutes(5));
		arrives(ride, 1);
		notices.run();
		notices.run();
		assertThat(told(hana)).containsExactly("DRIVER_HERE");
		assertThat(messages.params(hana.id(), "DRIVER_HERE")).contains("Stop 1");
	}

	@Test
	void neverLongBeforeTheTimeThePassengerWasTold() throws Exception {
		Published ride = way.today(4);
		UUID booking = booked(hana, ride, minutes(20));
		runs.at(ride.id(), 1, minutes(1));
		notices.run();
		assertThat(told(hana)).isEmpty();
		assertThat(decided(booking)).isFalse();
		boardsIn(db, booking, minutes(9));
		notices.run();
		assertThat(told(hana)).containsExactly("DRIVER_ARRIVING");
	}

	@Test
	void onlyWhoStillWaits() throws Exception {
		Passenger sara = api.passenger();
		Published gone = way.today(4);
		UUID missed = booked(hana, gone, minutes(2));
		runs.at(gone.id(), 2, minutes(5));
		Published ride = way.today(4);
		UUID aboard = booked(sara, ride, minutes(2));
		db.execute("UPDATE booking.bookings SET status = 'BOARDED', boarded_at = now(), boarding_method = 'MANUAL' WHERE id = ?", aboard);
		runs.at(ride.id(), 1, minutes(1));

		Passenger ruth = api.passenger();
		Published planned = way.today(4);
		booked(ruth, planned, minutes(2));
		db.execute("UPDATE ride.rides SET status = 'PUBLISHED', started_at = NULL WHERE id = ?", planned.id());
		notices.run();
		assertThat(told(hana)).as("the vehicle has passed").isEmpty();
		assertThat(decided(missed)).isTrue();
		assertThat(told(sara)).as("aboard").isEmpty();
		assertThat(told(ruth)).as("not even getting ready").isEmpty();
	}

	@Test
	void whoWasAcceptedWithTheVehicleNearHasJustBeenTold() throws Exception {
		Published ride = way.underWay(4);
		runs.at(ride.id(), 2, minutes(8));
		UUID booking = api.booked(hana, ride, 2, 4, 1);
		way.accept(ride, booking).andExpect(status().isOk());
		runs.at(ride.id(), 2, minutes(2));
		notices.run();
		assertThat(messages.to(hana.id())).containsExactly("JOIN_ACCEPTED");
		assertThat(decided(booking)).isTrue();
	}

	@Test
	void atTheBlockItSaysSoWithoutNamingIt() throws Exception {
		Published ride = way.today(4);
		UUID booking = booked(hana, ride, minutes(2));
		db.execute("UPDATE booking.bookings SET block_label = 'Site 2, Blk 14', "
				+ "block_location = ST_GeogFromText('POINT(38.71 9.012)'), "
				+ "pickup_surcharge_minor = 1000, passenger_payable_minor = passenger_payable_minor + 1000, pickup_at = pickup_at - interval '4 minutes' "
				+ "WHERE id = ?", booking);
		runs.at(ride.id(), 1, minutes(8));
		notices.run();
		assertThat(told(hana)).isEmpty();
		runs.at(ride.id(), 1, minutes(6));
		notices.run();
		assertThat(told(hana)).as("6 minutes from the stop, 2 from the block").containsExactly("DRIVER_ARRIVING");
		assertThat(messages.params(hana.id(), "DRIVER_ARRIVING")).contains("YOUR_BLOCK").doesNotContain("Blk 14");
	}

	@Test
	void oneThatFailsStopsNoOtherAndIsTriedAgain() throws Exception {
		Passenger sara = api.passenger();
		Published ride = way.today(4);
		UUID failing = booked(hana, ride, minutes(2));
		Published other = way.today(4);
		booked(sara, other, minutes(3));
		runs.at(ride.id(), 1, minutes(1));
		runs.at(other.id(), 1, minutes(1));
		notifier.failing.add(hana.id());
		notices.run();
		assertThat(told(sara)).hasSize(1);
		assertThat(told(hana)).as("rolled back together").isEmpty();
		assertThat(decided(failing)).isFalse();
		notifier.failing.clear();
		notices.run();
		assertThat(told(hana)).hasSize(1);
		assertThat(told(sara)).hasSize(1);
	}

	@Test
	void twoRoundsAtOnceTellEverybodyOnce() throws Exception {
		Published ride = way.today(4);
		UUID booking = booked(hana, ride, minutes(2));
		runs.at(ride.id(), 1, minutes(1));
		int others = ArrivalNotices.PAGE + 20;
		Reminders.copies(db, booking, others);
		together(Collections.nCopies(2, () -> {
			notices.run();
			return null;
		}));
		assertThat(db.resultQuery("SELECT count(*)::int, count(DISTINCT m.user_id)::int FROM notification.messages m "
				+ "JOIN booking.bookings b ON b.booker_user_id = m.user_id WHERE m.type = 'DRIVER_ARRIVING' "
				+ "AND b.ride_id = ?", ride.id()).fetchOne().intoList())
			.isEqualTo(List.of(others + 1, others + 1));
	}

}
