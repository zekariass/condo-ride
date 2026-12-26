package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.notification.application.Notifier;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.infrastructure.RideStore;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.ride.application.PublishedRides.morning;
import static com.condoride.api.ride.application.RideFixtures.together;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What drivers hear in the evening about the next day (API specification §3.15). */
@IntegrationTest
class TomorrowTripsTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideStore store;

	@Autowired
	PlaceService places;

	@Autowired
	Notifier notifier;

	@Autowired
	TransactionTemplate tx;

	private PublishedRides rides;

	private StoredMessages messages;

	@BeforeEach
	void setUp() {
		rides = new PublishedRides(mvc, db, tokens);
		messages = new StoredMessages(db);
	}

	private void runAt(String time, Notifier with) {
		Instant now = RideFixtures.addis(RideFixtures.today(), time);
		new TomorrowTrips(store, places, with, tx, Clock.fixed(now, ZoneOffset.UTC)).run();
	}

	private void runAt(String time) {
		runAt(time, notifier);
	}

	private List<String> told(Published ride) throws Exception {
		return messages.to(ride.driverId()).stream().filter("TRIPS_TOMORROW"::equals).toList();
	}

	@Test
	void oneRideOpensItselfAndSeveralHaveNoTarget() throws Exception {
		Published one = rides.publish(morning(1), 4);
		rides.another(one, morning(2), 4);
		Published late = rides.publish(morning(1).plusSeconds(36_000), 4);
		rides.another(late, morning(1), 4);
		runAt("19:00");
		runAt("19:01");
		assertThat(told(one)).hasSize(1);
		assertThat(messages.target(one.driverId(), "TRIPS_TOMORROW")).isEqualTo("DRIVER_RIDE " + one.id());
		assertThat(messages.params(one.driverId(), "TRIPS_TOMORROW")).contains("Stop 0", "Stop 4", "\"count\": 1");
		assertThat(told(late)).hasSize(1);
		assertThat(messages.target(late.driverId(), "TRIPS_TOMORROW")).isNull();
		assertThat(messages.params(late.driverId(), "TRIPS_TOMORROW")).contains("\"count\": 2");
	}

	@Test
	void notForCancelledRidesAndNotAfterMidnight() throws Exception {
		Published cancelled = rides.publish(morning(1), 4);
		rides.cancel(cancelled).andExpect(status().isOk());
		Published ride = rides.publish(morning(1), 4);
		runAt("06:00");
		assertThat(told(ride)).isEmpty();
		runAt("23:30");
		assertThat(told(ride)).hasSize(1);
		assertThat(told(cancelled)).isEmpty();
	}

	@Test
	void oneThatFailsStopsNoOther() throws Exception {
		Published failing = rides.publish(morning(1), 4);
		Published fine = rides.publish(morning(1), 4);
		runAt("19:00", notice -> {
			notifier.send(notice);
			if (notice.userId().equals(failing.driverId())) {
				throw new IllegalStateException("as the test wants it");
			}
		});
		assertThat(told(failing)).isEmpty();
		assertThat(told(fine)).hasSize(1);
		runAt("19:05");
		assertThat(told(failing)).hasSize(1);
		assertThat(told(fine)).hasSize(1);
	}

	@Test
	void twoRoundsAtOnceTellManyDriversOnce() throws Exception {
		Published ride = rides.publish(morning(1), 4);
		int others = TomorrowTrips.PAGE + 20;
		db.execute("""
				WITH people AS (
				  INSERT INTO identity.users (id, phone_e164)
				  SELECT gen_random_uuid(), '+2517' || ?::text || lpad(n::text, 4, '0') FROM generate_series(1, ?) n
				  RETURNING id
				), drivers AS (
				  INSERT INTO driver.driver_profiles
				  SELECT (jsonb_populate_record(d, jsonb_build_object('user_id', p.id))).*
				  FROM people p, driver.driver_profiles d WHERE d.user_id = ?
				  RETURNING user_id
				), copies AS (
				  INSERT INTO ride.rides
				  SELECT (jsonb_populate_record(r, jsonb_build_object('id', p.id, 'driver_id', p.id))).*
				  FROM people p, ride.rides r WHERE r.id = ?
				  RETURNING id
				)
				INSERT INTO ride.ride_stops
				SELECT (jsonb_populate_record(s, jsonb_build_object('ride_id', p.id))).*
				FROM people p, ride.ride_stops s WHERE s.ride_id = ?""",
				ThreadLocalRandom.current().nextInt(1000, 9999), others, ride.driverId(), ride.id(), ride.id());
		try {
			together(Collections.nCopies(2, () -> {
				runAt("19:00");
				return null;
			}));
			assertThat(db.resultQuery("SELECT count(*)::int, count(DISTINCT m.user_id)::int FROM notification.messages m "
					+ "JOIN ride.rides r ON r.driver_id = m.user_id WHERE m.type = 'TRIPS_TOMORROW' AND r.vehicle_id = ?",
					ride.vehicleId()).fetchOne().intoList()).isEqualTo(List.of(others + 1, others + 1));
		}
		finally {
			// The context is shared, and other tests count what they find.
			db.execute("DELETE FROM ride.ride_stops WHERE ride_id IN (SELECT id FROM ride.rides WHERE vehicle_id = ? "
					+ "AND id = driver_id)", ride.vehicleId());
			db.execute("DELETE FROM ride.rides WHERE vehicle_id = ? AND id = driver_id", ride.vehicleId());
		}
	}

}
