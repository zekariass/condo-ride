package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.OnTheWay.about;
import static com.condoride.api.booking.application.OnTheWay.board;
import static com.condoride.api.booking.application.OnTheWay.event;
import static com.condoride.api.booking.application.OnTheWay.paid;
import static com.condoride.api.booking.application.OnTheWay.stop;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Finding a ride on its way, joining it and rating its driver, with all modules as they are; and the ratings. */
@IntegrationTest
class SearchJoinRateTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private BookingApi api;

	private OnTheWay way;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
	}

	@Test
	void findJoinRideAndRate() throws Exception {
		Published ride = way.today(2);
		way.shouldHaveLeft(ride, Duration.ofMinutes(5));
		step(ride, "ready");
		Passenger hana = api.passenger();
		step(ride, "start");
		// Under way, but nobody knows where.
		assertThat(found(hana, ride)).isEmpty();
		api.send(OnTheWay.driver(ride), post("/v1/driver/locations"), """
				{"rideId":"%s","points":[{"lat":9.01012,"lng":38.70234,"recordedAt":"%s"}]}""".formatted(ride.id(),
				Instant.now()))
			.andExpect(status().isNoContent());

		List<String> pickups = found(hana, ride);
		assertThat(pickups).hasSize(1);
		String details = body(api.send(hana, get("/v1/rides/" + ride.id() + "?pickupPlaceId=" + ride.places().get(2)), "")
			.andExpect(jsonPath("$.bookable").value(true))
			.andExpect(jsonPath("$.needsDriverApproval").value(true))
			.andExpect(jsonPath("$.position.lat").value(9.01))
			.andExpect(jsonPath("$.position.lng").value(38.702)));
		assertThat(details).doesNotContain("38.7023", "9.0101");
		UUID booking = api.booked(hana, ride, 2, 4, 1);
		assertThat(Instant.parse(JsonPath.read(body(api.view(hana, booking)), "$.pickup.at")))
			.isEqualTo(Instant.parse(pickups.getFirst()));
		assertThat(found(hana, ride)).isEmpty();
		assertThat(found(api.passenger(), ride)).hasSize(1);

		way.accept(ride, booking).andExpect(status().isOk());
		refused(rate(hana, booking, "{\"stars\":5}"), 409, "INVALID_STATE");
		assertThat(way.results(ride, event("ARRIVED_AT_STOP", stop(2)), board(booking, "MANUAL", null),
				paid(booking, way.payable(booking)), event("DROPPED_OFF", about(booking))))
			.containsOnly("APPLIED");
		api.view(hana, booking).andExpect(jsonPath("$.canRate").value(true)).andExpect(jsonPath("$.rating").doesNotExist());
		rate(hana, booking, "{\"stars\":4,\"tags\":[\"ON_TIME\",\"FRIENDLY\",\"ON_TIME\"],\"comment\":\" Good trip \"}")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.stars").value(4))
			.andExpect(jsonPath("$.tags.length()").value(2))
			.andExpect(jsonPath("$.comment").value("Good trip"))
			.andExpect(jsonPath("$.createdAt").isNotEmpty());
		api.view(hana, booking).andExpect(jsonPath("$.canRate").value(false)).andExpect(jsonPath("$.rating.stars").value(4));
	}

	@Test
	void onlyAnOwnCompletedTripCanBeRatedOnceAndInTime() throws Exception {
		Published ride = way.today(4);
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, ride, 0, 4, 1);
		api.view(hana, booking).andExpect(jsonPath("$.canRate").value(false));
		refused(rate(hana, booking, "{\"stars\":5}"), 409, "INVALID_STATE");
		completed(booking);
		refused(rate(api.passenger(), booking, "{\"stars\":5}"), 404, "NOT_FOUND");
		refused(rate(OnTheWay.driver(ride), booking, "{\"stars\":5}"), 404, "NOT_FOUND");
		for (String invalid : List.of("{}", "{\"stars\":0}", "{\"stars\":6}", "{\"stars\":5,\"tags\":[\"NICE\"]}",
				"{\"stars\":5,\"tags\":[null]}", "{\"stars\":5,\"tags\":[\"ON_TIME\",\"FRIENDLY\",\"CLEAN_CAR\",\"SAFE_DRIVING\",\"LATE\"]}",
				"{\"stars\":5,\"comment\":\"" + "x".repeat(501) + "\"}")) {
			rate(hana, booking, invalid).andExpect(status().isBadRequest());
		}
		db.execute("UPDATE booking.bookings SET dropped_off_at = now() - interval '7 days 1 minute' WHERE id = ?", booking);
		api.view(hana, booking).andExpect(jsonPath("$.canRate").value(false));
		refused(rate(hana, booking, "{\"stars\":5}"), 409, "INVALID_STATE");
		db.execute("UPDATE booking.bookings SET dropped_off_at = now() - interval '6 days 23 hours' WHERE id = ?", booking);

		// Tapped twice, with different keys: one rating.
		assertThat(together(List.of(() -> outcome(rate(hana, booking, "{\"stars\":5,\"comment\":\"  \"}")),
				() -> outcome(rate(hana, booking, "{\"stars\":1}")))))
			.containsExactlyInAnyOrder("201", "409 INVALID_STATE");
		assertThat(db.fetchValue("SELECT count(*) FROM safety.ratings WHERE booking_id = ? AND ratee_user_id = ?", booking,
				ride.driverId()))
			.isEqualTo(1L);
		api.send(hana, get("/v1/bookings?scope=past"), "")
			.andExpect(jsonPath("$.items[0].rating.stars").isNumber())
			.andExpect(jsonPath("$.items[0].canRate").value(false));
	}

	@Test
	void theAverageAndTheNumberShowFromFiveRatingsOnTheNextDay() throws Exception {
		Published ride = way.today(4);
		int[] stars = { 5, 4, 4, 5, 4 };
		Passenger viewer = api.passenger();
		for (int i = 0; i < stars.length; i++) {
			details(viewer, ride).andExpect(jsonPath("$.driver.rating").doesNotExist());
			Passenger passenger = api.passenger();
			UUID booking = api.booked(passenger, ride, i % 2 * 2, i % 2 * 2 + 2, 1);
			completed(booking);
			rate(passenger, booking, "{\"stars\":" + stars[i] + "}").andExpect(status().isCreated());
		}
		// Today the driver could still tell who it was.
		details(viewer, ride).andExpect(jsonPath("$.driver.rating").doesNotExist())
			.andExpect(jsonPath("$.driver.ratingCount").doesNotExist());
		aDayLater(ride);
		details(viewer, ride).andExpect(jsonPath("$.driver.rating").value(4.4))
			.andExpect(jsonPath("$.driver.ratingCount").value(5));
		String page = body(search(viewer, ride, ",\"limit\":50"));
		assertThat(JsonPath.<List<Double>>read(page, "$.items[?(@.rideId == '" + ride.id() + "')].driver.rating"))
			.containsExactly(4.4);
		assertThat(JsonPath.<List<Integer>>read(page, "$.items[?(@.rideId == '" + ride.id() + "')].driver.ratingCount"))
			.containsExactly(5);
		// One more changes neither the number nor the average before tomorrow.
		Passenger cross = api.passenger();
		UUID another = api.booked(cross, ride, 0, 2, 1);
		completed(another);
		rate(cross, another, "{\"stars\":1}").andExpect(status().isCreated());
		details(viewer, ride).andExpect(jsonPath("$.driver.rating").value(4.4))
			.andExpect(jsonPath("$.driver.ratingCount").value(5));
		aDayLater(ride);
		details(viewer, ride).andExpect(jsonPath("$.driver.rating").value(3.8))
			.andExpect(jsonPath("$.driver.ratingCount").value(6));
		// A hidden one does not count.
		db.execute("UPDATE safety.ratings SET moderation_status = 'HIDDEN' WHERE id = "
				+ "ANY (SELECT id FROM safety.ratings WHERE ratee_user_id = ? LIMIT 2)", ride.driverId());
		details(viewer, ride).andExpect(jsonPath("$.driver.rating").doesNotExist());
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private void aDayLater(Published ride) {
		db.execute("UPDATE safety.ratings SET created_at = created_at - interval '1 day' WHERE ratee_user_id = ?",
				ride.driverId());
	}

	/** As the driver's events leave it. */
	private void completed(UUID booking) {
		db.execute("UPDATE booking.bookings SET status = 'COMPLETED', boarded_at = now(), boarding_method = 'PIN', "
				+ "boarding_offline = false, dropped_off_at = now(), cash_collection_status = 'COLLECTED', "
				+ "cash_recorded_at = now() WHERE id = ?", booking);
	}

	private ResultActions rate(Passenger passenger, UUID booking, String json) throws Exception {
		return api.send(passenger, post("/v1/bookings/" + booking + "/rating").header("Idempotency-Key",
				UUID.randomUUID().toString()), json);
	}

	private ResultActions details(Passenger passenger, Published ride) throws Exception {
		return api.send(passenger, get("/v1/rides/" + ride.id()), "").andExpect(status().isOk());
	}

	private void step(Published ride, String step) throws Exception {
		api.send(OnTheWay.driver(ride), post("/v1/driver/rides/" + ride.id() + "/" + step).header("Idempotency-Key",
				UUID.randomUUID().toString()), "{}").andExpect(status().isOk());
	}

	/** The pickup times of this ride, from stop 2 to stop 4: other tests have rides in the same streets. */
	private List<String> found(Passenger passenger, Published ride) throws Exception {
		return JsonPath.read(body(search(passenger, ride, ",\"limit\":50,\"tab\":\"ON_THE_WAY\"")),
				"$.items[?(@.rideId == '" + ride.id() + "')].pickup.at");
	}

	private ResultActions search(Passenger passenger, Published ride, String more) throws Exception {
		return api.send(passenger, post("/v1/rides/search"), """
				{"criteria":{"origin":{"placeId":"%s"},"destination":{"placeId":"%s"},"seats":1,"maxWalkMeters":0}%s}"""
			.formatted(ride.places().get(2), ride.places().get(4), more)).andExpect(status().isOk());
	}

}
