package com.condoride.api.reporting.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trips published and booked over HTTP, and then moved to days long ago that no other test uses. What happened on them
 * is written straight to the database: how it comes about has its own tests.
 */
final class ReportFixtures {

	private final MockMvc mvc;

	private final DSLContext db;

	private final AccessTokens tokens;

	private final PublishedRides rides;

	ReportFixtures(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.mvc = mvc;
		this.db = db;
		this.tokens = tokens;
		this.rides = new PublishedRides(mvc, db, tokens);
	}

	/** 5 stops 3 km apart, on a route and with a driver of its own. */
	Published trip(int seats) throws Exception {
		return rides.publish(PublishedRides.morning(2), seats);
	}

	Published another(Published by, int seats) throws Exception {
		return rides.another(by, PublishedRides.morning(3), seats);
	}

	UUID passenger() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164, first_name, last_name) VALUES (?, ?, 'Hana', 'Bekele')", id,
				"+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999));
		return id;
	}

	/** By a new passenger, in cash. */
	UUID booked(Published ride, int from, int to, int seats) throws Exception {
		String bearer = "Bearer " + tokens.issueForUser(passenger(), List.of("PASSENGER")).value();
		String quote = send(bearer, "/v1/fare-quotes", """
				{"rideId":"%s","pickupPlaceId":"%s","dropoffPlaceId":"%s","seats":%d}""".formatted(ride.id(),
				ride.places().get(from), ride.places().get(to), seats));
		return UUID.fromString(JsonPath.read(send(bearer, "/v1/bookings", """
				{"fareQuoteId":"%s","paymentMethod":"CASH","source":"BROWSE"}""".formatted(
				JsonPath.<String>read(quote, "$.quoteId"))), "$.id"));
	}

	private String send(String bearer, String path, String json) throws Exception {
		return mvc
			.perform(post(path).header(HttpHeaders.AUTHORIZATION, bearer)
				.header("Idempotency-Key", UUID.randomUUID().toString())
				.contentType(MediaType.APPLICATION_JSON)
				.content(json))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
	}

	void moved(Published ride, Instant departure) {
		String at = departure.toString();
		db.execute("UPDATE ride.rides SET departure_at = ?::timestamptz, arrival_at = ?::timestamptz + interval '40 minutes', "
				+ "booking_cutoff_at = ?::timestamptz WHERE id = ?", at, at, at, ride.id());
	}

	void started(Published ride, Instant at) {
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = ?::timestamptz WHERE id = ?", at.toString(),
				ride.id());
	}

	void completed(Published ride, Instant started, Instant completed) {
		db.execute("UPDATE ride.rides SET status = 'COMPLETED', started_at = ?::timestamptz, "
				+ "completed_at = ?::timestamptz WHERE id = ?", started.toString(), completed.toString(), ride.id());
	}

	void calledOff(Published ride, Instant at) {
		db.execute("UPDATE ride.rides SET status = 'CANCELLED', cancelled_at = ?::timestamptz, cancel_reason = 'x' "
				+ "WHERE id = ?", at.toString(), ride.id());
	}

	void confirmed(UUID booking, Instant at) {
		db.execute("UPDATE booking.bookings SET confirmed_at = ?::timestamptz WHERE id = ?", at.toString(), booking);
	}

	void carried(UUID booking) {
		db.execute("UPDATE booking.bookings SET status = 'COMPLETED', boarded_at = now(), boarding_method = 'PIN', "
				+ "dropped_off_at = now(), cash_collection_status = 'COLLECTED' WHERE id = ?", booking);
	}

	/** The seats become free again, as the booking module does it. */
	void left(UUID booking, String status, Instant at) {
		db.execute("UPDATE ride.ride_segments s SET seats_reserved = seats_reserved - b.seats FROM booking.bookings b "
				+ "WHERE b.id = ? AND s.ride_id = b.ride_id AND s.seq >= b.pickup_seq AND s.seq < b.dropoff_seq", booking);
		if ("CANCELLED".equals(status)) {
			db.execute("UPDATE booking.bookings SET status = 'CANCELLED', cancelled_at = ?::timestamptz, "
					+ "cancelled_by_type = 'PASSENGER' WHERE id = ?", at.toString(), booking);
		}
		else {
			db.execute("UPDATE booking.bookings SET status = ? WHERE id = ?", status, booking);
		}
	}

	void settled(Published ride, Instant at, int riders, long cash, long commission, long waived) {
		db.execute("INSERT INTO settlement.ride_earnings (ride_id, driver_id, completed_at, riders, seats_offered, "
				+ "digital_fares_minor, cash_fares_minor, commission_digital_minor, commission_cash_minor, waived_minor, "
				+ "net_to_earnings_minor, journal_ids, computed_at) VALUES (?, ?, ?::timestamptz, ?, 4, 0, ?, 0, ?, ?, 0, '{}', "
				+ "now())", ride.id(), ride.driverId(), at.toString(), riders, cash, commission, waived);
	}

	void direction(Published ride, String direction) {
		db.execute("UPDATE geo.routes SET direction_type = ? WHERE id = ?", direction, ride.routeId());
	}

	/** Of the first route; the second one leads back to it. */
	UUID community(Published there, Published back) {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO geo.communities (id, slug, name_en, name_am, centroid, status) "
				+ "VALUES (?, ?, 'Test', 'ሙከራ', ST_MakePoint(38.7, 9.01)::geography, 'ACTIVE')", id, "test-" + id);
		db.execute("UPDATE geo.routes SET origin_community_id = ? WHERE id = ?", id, there.routeId());
		db.execute("UPDATE geo.routes SET reverse_route_id = ? WHERE id = ?", there.routeId(), back.routeId());
		return id;
	}

	void searched(UUID person, Published on, Instant from, Instant to, int results) {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO demand.match_searches (id, passenger_user_id, path, criteria, weights_version, "
				+ "result_count, top_results, route_count, created_at) VALUES (?, ?, 'BROWSE', '{}', 1, ?, '[]', 1, "
				+ "?::timestamptz)", id, person, results, from.toString());
		db.execute("INSERT INTO demand.search_routes (search_id, route_id, passenger_user_id, seats, wanted_from, wanted_to) "
				+ "VALUES (?, ?, ?, 1, ?::timestamptz, ?::timestamptz)", id, on.routeId(), person, from.toString(),
				to.toString());
	}

	long fare(UUID booking) {
		return db.resultQuery("SELECT fare_total_minor FROM booking.bookings WHERE id = ?", booking)
			.fetchOne(0, Long.class);
	}

}
