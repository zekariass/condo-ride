package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

import com.condoride.api.IntegrationTest;
import com.condoride.api.geo.application.RoutingProvider;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import com.condoride.api.ride.application.RidePassengers.Count;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A ride that is about to leave, for the tests of running rides. They say themselves what the booking module would
 * answer ({@link #passengers}), and share one context with a real port for the WebSocket.
 */
@IntegrationTest(webEnvironment = WebEnvironment.RANDOM_PORT)
abstract class RunningRideTest {

	/** 5 stops, 3 km and 10 minutes apart, on a line from west to east. */
	static final double LAT = 9.01;

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideEventProbe events;

	@Autowired
	RideRuns runs;

	@Autowired
	Rides rides;

	@Autowired
	TransactionTemplate tx;

	@MockitoBean
	RidePassengers passengers;

	@MockitoSpyBean
	RoutingProvider routing;

	RideFixtures fixtures;

	Driver driver;

	Route route;

	@BeforeEach
	void setUp() {
		fixtures = new RideFixtures(mvc, db, tokens);
		driver = fixtures.driver();
		route = fixtures.route();
		when(passengers.count(any())).thenReturn(new Count(0, 0, 0));
		when(passengers.notResolvedAt(any(), anyInt())).thenReturn(List.of());
	}

	/** Published for the day after tomorrow, then moved to this many minutes from now. */
	UUID ride(int minutesToDeparture) throws Exception {
		return ride(minutesToDeparture, null);
	}

	/** @param member one more member of the publish request, or {@code null} */
	UUID ride(int minutesToDeparture, String member) throws Exception {
		String request = RideFixtures.ride(driver, route, RideFixtures.morning(2), 4);
		UUID id = UUID.fromString(JsonPath.read(RideFixtures.body(fixtures
			.as(driver, post("/v1/driver/rides"), member == null ? request : RideFixtures.with(request, member))
			.andExpect(status().isCreated())), "$.id"));
		departsIn(id, minutesToDeparture);
		return id;
	}

	/** A conditional deadline moves to 30 minutes before the departure. */
	void departsIn(UUID ride, int minutes) {
		Instant departure = Instant.now().truncatedTo(ChronoUnit.SECONDS).plusSeconds(minutes * 60L);
		db.execute("UPDATE ride.rides SET departure_at = ?::timestamptz, arrival_at = ?::timestamptz + interval '40 minutes', "
				+ "booking_cutoff_at = ?::timestamptz - interval '10 minutes', conditional_deadline_at = CASE departure_commitment "
				+ "WHEN 'CONDITIONAL' THEN ?::timestamptz - interval '30 minutes' END WHERE id = ?", departure.toString(),
				departure.toString(), departure.toString(), departure.toString(), ride);
		db.execute("UPDATE ride.ride_stops SET planned_arrival_at = ?::timestamptz + seq * interval '10 minutes', "
				+ "planned_departure_at = ?::timestamptz + seq * interval '10 minutes' WHERE ride_id = ?",
				departure.toString(), departure.toString(), ride);
	}

	ResultActions step(UUID ride, String step) throws Exception {
		return step(ride, step, "{}");
	}

	ResultActions step(UUID ride, String step, String body) throws Exception {
		return fixtures.as(driver, post("/v1/driver/rides/" + ride + "/" + step), body);
	}

	/** On its way since this many seconds. */
	UUID started(int secondsAgo) throws Exception {
		UUID ride = ride(5);
		step(ride, "start").andExpect(status().isOk());
		db.execute("UPDATE ride.rides SET started_at = now() - ? * interval '1 second', "
				+ "ready_at = now() - ? * interval '1 second' WHERE id = ?", secondsAgo, secondsAgo, ride);
		return ride;
	}

	/** @param metres along the route */
	static String point(double metres, Instant at) {
		return point(LAT, 38.7 + metres / 12_000 * 0.08, at, "");
	}

	static String point(double lat, double lng, Instant at, String more) {
		return "{\"lat\":%s,\"lng\":%s,\"recordedAt\":\"%s\"%s}".formatted(lat, lng, at, more);
	}

	ResultActions report(Driver by, UUID ride, String... points) throws Exception {
		return fixtures.as(by, post("/v1/driver/locations"),
				"{\"rideId\":\"" + ride + "\",\"points\":[" + String.join(",", points) + "]}");
	}

	void reported(UUID ride, String... points) throws Exception {
		report(driver, ride, points).andExpect(status().isNoContent());
	}

	ResultActions live(UUID ride, String bearer) throws Exception {
		return mvc.perform(get("/v1/rides/" + ride + "/live").header(HttpHeaders.AUTHORIZATION, bearer));
	}

	String bearer(UUID user) {
		return "Bearer " + token(user);
	}

	String token(UUID user) {
		return tokens.issueForUser(user, List.of("PASSENGER")).value();
	}

	String statusOf(UUID ride) {
		return db.fetchValue("SELECT status FROM ride.rides WHERE id = ?", ride).toString();
	}

	static void eventually(BooleanSupplier condition) throws InterruptedException {
		Instant deadline = Instant.now().plusSeconds(15);
		while (!condition.getAsBoolean() && Instant.now().isBefore(deadline)) {
			Thread.sleep(50);
		}
		assertThat(condition.getAsBoolean()).isTrue();
	}

}
