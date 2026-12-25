package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.jayway.jsonpath.JsonPath;

import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A driver at work: rides that leave today, and what the driver sends on the way. */
final class OnTheWay {

	final BookingApi api;

	final RideRunsStandIn runs;

	OnTheWay(BookingApi api, RideRunsStandIn runs) {
		this.api = api;
		this.runs = runs;
	}

	/** Leaves in an hour, so it can still be booked. */
	Published today(int seats) throws Exception {
		return api.rides.publish(Instant.now().plus(Duration.ofHours(1)), seats);
	}

	/** Moves the ride and its bookings, as if its departure had been planned this long ago. */
	void shouldHaveLeft(Published ride, Duration ago) {
		String by = (Duration.between(Instant.now(), ride.departureAt()).toSeconds() + ago.toSeconds()) + " seconds";
		api.db.execute("UPDATE ride.rides SET departure_at = departure_at - ?::interval, arrival_at = arrival_at - ?::interval, "
				+ "booking_cutoff_at = booking_cutoff_at - ?::interval WHERE id = ?", by, by, by, ride.id());
		api.db.execute("UPDATE ride.ride_stops SET planned_arrival_at = planned_arrival_at - ?::interval, "
				+ "planned_departure_at = planned_departure_at - ?::interval WHERE ride_id = ?", by, by, ride.id());
		api.db.execute("UPDATE booking.bookings SET pickup_at = pickup_at - ?::interval, dropoff_at = dropoff_at - ?::interval "
				+ "WHERE ride_id = ?", by, by, ride.id());
	}

	/** Started, and 5 minutes away from its second stop. */
	Published underWay(int seats) throws Exception {
		Published ride = today(seats);
		leave(ride);
		return ride;
	}

	void leave(Published ride) {
		shouldHaveLeft(ride, Duration.ofMinutes(5));
		runs.start(ride.id());
		runs.at(ride.id(), 1, Duration.ofMinutes(5));
	}

	static Passenger driver(Published ride) {
		return new Passenger(ride.driverId(), ride.driverBearer());
	}

	// ------------------------------------------------------------------------------------------------ requests

	ResultActions manifest(Published ride) throws Exception {
		return api.send(driver(ride), get("/v1/driver/rides/" + ride.id() + "/manifest"), "");
	}

	ResultActions send(Published ride, String... events) throws Exception {
		return api.send(driver(ride), post("/v1/driver/rides/" + ride.id() + "/events"),
				"{\"events\":[" + String.join(",", events) + "]}");
	}

	/** One result per event: {@code APPLIED}, {@code DUPLICATE flagged}, {@code REJECTED CODE_INVALID}. */
	List<String> results(Published ride, String... events) throws Exception {
		String body = BookingApi.body(send(ride, events).andExpect(status().isOk()));
		List<java.util.Map<String, Object>> results = JsonPath.read(body, "$.results");
		return results.stream()
			.map(result -> result.get("result") + (result.containsKey("code") ? " " + result.get("code") : "")
					+ (Boolean.TRUE.equals(result.get("flagged")) ? " flagged" : ""))
			.toList();
	}

	String result(Published ride, String event) throws Exception {
		return results(ride, event).getFirst();
	}

	ResultActions complete(Published ride) throws Exception {
		return keyed(ride, "/v1/driver/rides/" + ride.id() + "/complete", "{}");
	}

	ResultActions requests(Published ride) throws Exception {
		return api.send(driver(ride), get("/v1/driver/rides/" + ride.id() + "/requests"), "");
	}

	ResultActions accept(Published ride, UUID bookingId) throws Exception {
		return keyed(ride, "/v1/driver/bookings/" + bookingId + "/accept", "{}");
	}

	ResultActions reject(Published ride, UUID bookingId) throws Exception {
		return keyed(ride, "/v1/driver/bookings/" + bookingId + "/reject", "{\"reason\":\" No room for bags \"}");
	}

	private ResultActions keyed(Published ride, String path, String json) throws Exception {
		return api.send(driver(ride), post(path).header("Idempotency-Key", UUID.randomUUID().toString()), json);
	}

	// ------------------------------------------------------------------------------------------------ events

	static String event(UUID id, String type, Instant at, String members) {
		return "{\"eventId\":\"%s\",\"type\":\"%s\",\"deviceRecordedAt\":\"%s\"%s}".formatted(id, type, at,
				members.isEmpty() ? "" : "," + members);
	}

	static String event(String type, String members) {
		return event(UUID.randomUUID(), type, Instant.now(), members);
	}

	static String about(UUID bookingId) {
		return "\"bookingId\":\"" + bookingId + "\"";
	}

	static String stop(int seq) {
		return "\"stopSeq\":" + seq;
	}

	static String board(UUID bookingId, String method, String code) {
		return event("BOARDED", about(bookingId) + ",\"method\":\"" + method + "\""
				+ (code == null ? "" : ",\"code\":\"" + code + "\""));
	}

	static String paid(UUID bookingId, long amount) {
		return event("CASH_COLLECTED", about(bookingId) + ",\"amountMinor\":" + amount);
	}

	/** At the stop with this index: the fixture's stops lie 0.02 degrees apart. */
	static String location(int stop) {
		return "\"location\":{\"lat\":9.01,\"lng\":" + (38.7 + stop * 0.02) + "}";
	}

	long payable(UUID bookingId) {
		return api.db.resultQuery("SELECT passenger_payable_minor FROM booking.bookings WHERE id = ?", bookingId)
			.fetchOne(0, Long.class);
	}

}
