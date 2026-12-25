package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BooleanSupplier;

import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Passengers who quote, book and cancel over HTTP, and what the database says afterwards. */
final class BookingApi {

	final MockMvc mvc;

	final DSLContext db;

	final AccessTokens tokens;

	final PublishedRides rides;

	BookingApi(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.mvc = mvc;
		this.db = db;
		this.tokens = tokens;
		this.rides = new PublishedRides(mvc, db, tokens);
	}

	record Passenger(UUID id, String bearer) {
	}

	Passenger passenger() {
		UUID id = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164, first_name, last_name) VALUES (?, ?, 'Hana', 'Bekele')", id,
				"+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999));
		return new Passenger(id, "Bearer " + tokens.issueForUser(id, List.of("PASSENGER")).value());
	}

	// ------------------------------------------------------------------------------------------------ requests

	/** @param from index of the pickup stop on the route, {@code to} of the drop-off */
	ResultActions quote(Passenger passenger, Published ride, int from, int to, int seats) throws Exception {
		return quote(passenger, ride.id(), ride.places().get(from), ride.places().get(to), seats);
	}

	ResultActions quote(Passenger passenger, UUID rideId, UUID from, UUID to, int seats) throws Exception {
		return send(passenger, post("/v1/fare-quotes"), """
				{"rideId":"%s","pickupPlaceId":"%s","dropoffPlaceId":"%s","seats":%d}""".formatted(rideId, from, to, seats));
	}

	String quoted(Passenger passenger, Published ride, int from, int to, int seats) throws Exception {
		return read(quote(passenger, ride, from, to, seats).andExpect(status().isCreated()), "$.quoteId");
	}

	ResultActions book(Passenger passenger, String quoteId) throws Exception {
		return book(passenger, quoteId, UUID.randomUUID().toString());
	}

	ResultActions book(Passenger passenger, String quoteId, String key) throws Exception {
		return send(passenger, post("/v1/bookings").header("Idempotency-Key", key), booking(quoteId, "CASH"));
	}

	static String booking(String quoteId, String method) {
		return "{\"fareQuoteId\":\"%s\",\"paymentMethod\":\"%s\",\"source\":\"BROWSE\"}".formatted(quoteId, method);
	}

	UUID booked(Passenger passenger, Published ride, int from, int to, int seats) throws Exception {
		return UUID.fromString(read(book(passenger, quoted(passenger, ride, from, to, seats))
			.andExpect(status().isCreated()), "$.id"));
	}

	ResultActions view(Passenger passenger, UUID bookingId) throws Exception {
		return send(passenger, get("/v1/bookings/" + bookingId), "");
	}

	ResultActions preview(Passenger passenger, UUID bookingId) throws Exception {
		return send(passenger, get("/v1/bookings/" + bookingId + "/cancellation-preview"), "");
	}

	String token(Passenger passenger, UUID bookingId) throws Exception {
		return read(preview(passenger, bookingId).andExpect(status().isOk()), "$.previewToken");
	}

	ResultActions cancel(Passenger passenger, UUID bookingId, String token) throws Exception {
		return send(passenger,
				post("/v1/bookings/" + bookingId + "/cancel").header("Idempotency-Key", UUID.randomUUID().toString()),
				"{\"previewToken\":\"%s\",\"reason\":\" Plans changed \"}".formatted(token));
	}

	ResultActions send(Passenger passenger, MockHttpServletRequestBuilder request, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, passenger.bearer());
		if (!json.isEmpty()) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	static <T> T read(ResultActions result, String path) throws Exception {
		return JsonPath.read(body(result), path);
	}

	/** {@code 201}, or the status and code of the problem: {@code 409 SEATS_UNAVAILABLE}. */
	static String outcome(ResultActions result) throws Exception {
		MockHttpServletResponse response = result.andReturn().getResponse();
		return response.getStatus() < 300 ? Integer.toString(response.getStatus())
				: response.getStatus() + " " + read(result, "$.code");
	}

	static ResultActions refused(ResultActions result, int httpStatus, String code) throws Exception {
		return result.andExpect(status().is(httpStatus))
			.andExpect(jsonPath("$.code").value(code))
			.andExpect(jsonPath("$.detail").isNotEmpty());
	}

	// ------------------------------------------------------------------------------------------------ database

	/** Seats taken per segment; fails unless they are exactly the seats of the ride's active and completed bookings. */
	List<Integer> seats(Published ride) {
		List<Integer> reserved = db.resultQuery(
				"SELECT seats_reserved::int FROM ride.ride_segments WHERE ride_id = ? ORDER BY seq", ride.id())
			.fetch(0, Integer.class);
		assertThat(reserved).as("counters and active allocations")
			.isEqualTo(db.resultQuery("SELECT coalesce(sum(a.seats), 0)::int FROM ride.ride_segments s "
					+ "LEFT JOIN booking.booking_segment_allocations a ON a.ride_id = s.ride_id AND a.segment_seq = s.seq "
					+ "AND a.status = 'ACTIVE' WHERE s.ride_id = ? GROUP BY s.seq ORDER BY s.seq", ride.id())
				.fetch(0, Integer.class));
		assertThat(reserved).as("counters and active bookings")
			.isEqualTo(db.resultQuery("SELECT coalesce(sum(b.seats), 0)::int FROM ride.ride_segments s "
					+ "LEFT JOIN booking.bookings b ON b.ride_id = s.ride_id AND s.seq >= b.pickup_seq AND s.seq < b.dropoff_seq "
					+ "AND b.status IN ('HELD', 'PENDING_DRIVER_APPROVAL', 'CONFIRMED', 'BOARDED', 'COMPLETED') "
					+ "WHERE s.ride_id = ? GROUP BY s.seq ORDER BY s.seq", ride.id())
				.fetch(0, Integer.class));
		return reserved;
	}

	String storedStatus(UUID bookingId) {
		return db.resultQuery("SELECT status FROM booking.bookings WHERE id = ?", bookingId).fetchOne(0, String.class);
	}

	List<String> history(UUID bookingId) {
		return db.resultQuery("SELECT coalesce(from_status, 'null') || '>' || to_status || ' ' || actor_type || ' ' "
				+ "|| coalesce(reason, '-') FROM booking.booking_status_history WHERE booking_id = ? ORDER BY at, id",
				bookingId).fetch(0, String.class);
	}

	/** Turns a cash booking into one that waits for payment; nothing creates those before M6. */
	void hold(UUID bookingId, Duration left) {
		db.execute("UPDATE booking.bookings SET status = 'HELD', confirmed_at = NULL, payment_method = 'GATEWAY', "
				+ "payment_status = 'PENDING', cash_collection_status = 'NOT_APPLICABLE', "
				+ "hold_expires_at = now() + ? * interval '1 second' WHERE id = ?", left.toSeconds(), bookingId);
	}

	/** As if the driver owed more commission than allowed; the ledger knows nothing of it. */
	void restrict(UUID driverId) {
		db.execute("INSERT INTO settlement.driver_cash_positions (driver_id, unsettled_rides_count, outstanding_minor, "
				+ "max_rides_threshold, max_amount_threshold_minor, cash_eligible, restriction_reason) "
				+ "VALUES (?, 10, 1000, 10, 100000, false, 'MAX_RIDES') ON CONFLICT (driver_id) DO UPDATE SET "
				+ "unsettled_rides_count = 10, max_rides_threshold = 10, cash_eligible = false, "
				+ "restriction_reason = 'MAX_RIDES'", driverId);
	}

	// ------------------------------------------------------------------------------------------------ threads

	/** Runs the tasks at the same moment, each on its own thread, and returns their results in order. */
	static <T> List<T> together(List<Callable<T>> tasks) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (var threads = Executors.newFixedThreadPool(tasks.size())) {
			List<Future<T>> running = new ArrayList<>();
			for (Callable<T> task : tasks) {
				running.add(threads.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : running) {
				results.add(future.get());
			}
			return results;
		}
	}

	static void await(BooleanSupplier condition) throws InterruptedException {
		long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("condition not met within 10 s");
			}
			Thread.sleep(50);
		}
	}

}
