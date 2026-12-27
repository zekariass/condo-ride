package com.condoride.api.demand.application;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static com.condoride.api.ride.application.RideFixtures.body;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A route in a place of its own, so that a test finds only its own rides, and passengers who look for them. */
final class DemandFixtures {

	/** One metre of latitude, in degrees. */
	private static final double METRE = 1 / 111_195.0;

	final RideFixtures rides;

	/** 5 stops, 10 minutes and about 2 km apart. */
	final Route route;

	private final MockMvc mvc;

	private final DSLContext db;

	private final AccessTokens tokens;

	private final double lat = ThreadLocalRandom.current().nextDouble(1, 14);

	private final double lng = ThreadLocalRandom.current().nextDouble(20, 60);

	DemandFixtures(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.mvc = mvc;
		this.db = db;
		this.tokens = tokens;
		this.rides = new RideFixtures(mvc, db, tokens);
		this.route = rides.route();
		for (int i = 0; i < route.places().size(); i++) {
			move(stop(i), i, 0);
		}
	}

	record Passenger(UUID id, String bearer) {
	}

	Passenger passenger() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164, first_name, last_name) VALUES (?, ?, 'Hana', 'Bekele')", id,
				"+2517" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999));
		return new Passenger(id, "Bearer " + tokens.issueForUser(id, List.of("PASSENGER")).value());
	}

	UUID stop(int index) {
		return route.places().get(index);
	}

	/** To this many metres north of where the stop with this index is. */
	void move(UUID place, int stop, double metresNorth) {
		db.execute("UPDATE geo.places SET location = ST_MakePoint(?, ?)::geography WHERE id = ?", lng + stop * 0.02,
				lat + metresNorth * METRE, place);
	}

	/** An ACTIVE place on no route. */
	UUID placeNear(int stop, double metresNorth) {
		UUID id = rides.place(9);
		move(id, stop, metresNorth);
		return id;
	}

	UUID published(Driver by, Instant departure, int seats) throws Exception {
		return publish(by, RideFixtures.ride(by, route, departure, seats));
	}

	UUID publish(Driver by, String request) throws Exception {
		return UUID.fromString(JsonPath.read(
				body(rides.as(by, post("/v1/driver/rides"), request).andExpect(status().isCreated())), "$.id"));
	}

	/** Started 5 minutes ago, 10 minutes away from stop 1, as the ride module stores it. */
	void leave(UUID ride) {
		Instant now = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		Instant departure = db.resultQuery("SELECT departure_at FROM ride.rides WHERE id = ?", ride)
			.fetchOne(0, java.time.OffsetDateTime.class)
			.toInstant();
		String by = Duration.between(now.minus(Duration.ofMinutes(5)), departure).toSeconds() + " seconds";
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = now() - interval '5 minutes', "
				+ "departure_at = departure_at - ?::interval, arrival_at = arrival_at - ?::interval, "
				+ "booking_cutoff_at = booking_cutoff_at - ?::interval WHERE id = ?", by, by, by, ride);
		db.execute("UPDATE ride.ride_stops SET planned_arrival_at = planned_arrival_at - ?::interval, "
				+ "planned_departure_at = planned_departure_at - ?::interval, "
				+ "departed_at = CASE WHEN seq = 0 THEN now() END WHERE ride_id = ?", by, by, ride);
		db.execute("INSERT INTO ride.ride_positions (ride_id, recorded_at, location, offset_m, offset_at, legs_from, "
				+ "legs_stop_seqs, legs_drive_s, legs_approximate) VALUES (?, now(), ST_MakePoint(38.7, 9.01)::geography, 10, "
				+ "now(), now(), '{1,2,3,4}', '{600,1200,1800,2400}', false)", ride);
	}

	/** Completed rides of the ride's driver, the last of them this many days ago. */
	void history(UUID ride, int count, int daysAgo, Duration late) {
		db.resultQuery("INSERT INTO ride.rides (id, driver_id, vehicle_id, vehicle_category_code, route_version_id, "
				+ "route_direction_type, status, departure_at, arrival_at, booking_cutoff_at, seats_total, "
				+ "full_route_fare_minor, cash_allowed, digital_allowed, published_at, started_at, completed_at) "
				+ "SELECT gen_random_uuid(), driver_id, vehicle_id, vehicle_category_code, route_version_id, "
				+ "route_direction_type, 'COMPLETED', t, t + interval '40 minutes', t, seats_total, full_route_fare_minor, "
				+ "cash_allowed, digital_allowed, t, t + ?::interval, t + interval '1 hour' FROM ride.rides, "
				+ "generate_series(1, ?) n, LATERAL (SELECT now() - (? * interval '1 day') - (n * interval '1 minute') AS t) "
				+ "WHERE id = ? RETURNING id", late.toSeconds() + " seconds", count, daysAgo, ride)
			.fetchInto(UUID.class)
			.forEach(copy -> RideFixtures.copyPath(db, ride, copy));
	}

	// ------------------------------------------------------------------------------------------------ requests

	/** @param more further members of the criteria, or {@code null} */
	String criteria(int from, int to, int seats, String more) {
		return criteria(place(stop(from)), place(stop(to)), seats, more);
	}

	static String criteria(String origin, String destination, int seats, String more) {
		return "{\"origin\":%s,\"destination\":%s,\"seats\":%d%s}".formatted(origin, destination, seats,
				more == null ? "" : "," + more);
	}

	static String place(UUID id) {
		return "{\"placeId\":\"" + id + "\"}";
	}

	/** This many metres north of a stop. */
	String point(int stop, double metresNorth) {
		return "{\"point\":{\"lat\":%s,\"lng\":%s}}".formatted(lat + metresNorth * METRE, lng + stop * 0.02);
	}

	static String window(Instant start, Instant end, String semantics) {
		return "\"window\":{\"start\":\"%s\",\"end\":\"%s\",\"semantics\":\"%s\"}".formatted(start, end, semantics);
	}

	ResultActions send(Passenger who, MockHttpServletRequestBuilder request, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, who.bearer());
		if (!json.isEmpty()) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	ResultActions browse(Passenger who, String criteria) throws Exception {
		return send(who, post("/v1/rides/search"), "{\"criteria\":" + criteria + "}");
	}

	/** @param more further members of the request, or {@code null} */
	ResultActions smart(Passenger who, String criteria, String more) throws Exception {
		return send(who, post("/v1/rides/smart-search"),
				"{\"criteria\":" + criteria + (more == null ? "" : "," + more) + "}");
	}

	/** @param from index of the stop; {@code more} further members, or {@code null} */
	String alert(int from, int to, int days, String start, String end, String more) {
		return alert(stop(from), stop(to), days, start, end, more);
	}

	static String alert(UUID from, UUID to, int days, String start, String end, String more) {
		return """
				{"originPlaceId":"%s","destinationPlaceId":"%s","daysOfWeek":%d,"windowStart":"%s","windowEnd":"%s"%s}"""
			.formatted(from, to, days, start, end, more == null ? "" : "," + more);
	}

	UUID booked(Passenger who, UUID ride, int from, int to, int seats) throws Exception {
		String quote = body(send(who, post("/v1/fare-quotes"), """
				{"rideId":"%s","pickupPlaceId":"%s","dropoffPlaceId":"%s","seats":%d}""".formatted(ride, stop(from),
				stop(to), seats)).andExpect(status().isCreated()));
		return UUID.fromString(JsonPath.read(body(send(who, keyed("/v1/bookings"), """
				{"fareQuoteId":"%s","paymentMethod":"CASH","source":"ROUTE_ALERT"}""".formatted(
				JsonPath.<String>read(quote, "$.quoteId")))
			.andExpect(status().isCreated())), "$.id"));
	}

	void cancelled(Passenger who, UUID booking) throws Exception {
		String preview = body(send(who, get("/v1/bookings/" + booking + "/cancellation-preview"), ""));
		send(who, keyed("/v1/bookings/" + booking + "/cancel"),
				"{\"previewToken\":\"%s\",\"reason\":\"Plans changed\"}".formatted(JsonPath.<String>read(preview, "$.previewToken")))
			.andExpect(status().isOk());
	}

	/** Boarded, paid and dropped off, as the driver's phone reports it. */
	void completed(UUID booking) {
		db.execute("UPDATE booking.bookings SET status = 'COMPLETED', boarded_at = now(), boarding_method = 'PIN', "
				+ "dropped_off_at = now(), cash_collection_status = 'COLLECTED' WHERE id = ?", booking);
	}

	private static MockHttpServletRequestBuilder keyed(String path) {
		return post(path).header("Idempotency-Key", UUID.randomUUID().toString());
	}

	UUID saved(Passenger who, String alert) throws Exception {
		return UUID.fromString(JsonPath.read(
				body(send(who, post("/v1/me/saved-routes"), alert).andExpect(status().isCreated())), "$.id"));
	}

}
