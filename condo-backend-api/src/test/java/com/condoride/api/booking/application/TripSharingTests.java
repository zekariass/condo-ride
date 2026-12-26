package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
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
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Links to follow a trip, with the real vehicle position (safety module). */
@IntegrationTest
class TripSharingTests {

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
	void showsTheTripFromTheStopToTheArrivalAndNothingAfterwards() throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, ride, 1, 3, 1);
		String token = share(hana, booking);

		String waiting = body(open(token).andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(header().string("X-Robots-Tag", "noindex"))
			.andExpect(jsonPath("$.state").value("WAITING"))
			.andExpect(jsonPath("$.name").value("Hana"))
			.andExpect(jsonPath("$.driverSharing").value(false))
			.andExpect(jsonPath("$.details.vehicle.plate").isNotEmpty())
			.andExpect(jsonPath("$.details.driverFirstName").isNotEmpty())
			.andExpect(jsonPath("$.details.from.nameEn").isNotEmpty())
			.andExpect(jsonPath("$.details.to.at").isNotEmpty())
			.andExpect(jsonPath("$.details.position").doesNotExist())
			.andExpect(jsonPath("$.help").doesNotExist()));
		assertThat(waiting).doesNotContain("Bekele", "+251", booking.toString(), ride.id().toString(),
				hana.id().toString(), ride.driverId().toString());

		leaves(ride);
		drivesAt(ride, 0.5);
		open(token).andExpect(jsonPath("$.state").value("WAITING"))
			.andExpect(jsonPath("$.details.position.lng").isNumber())
			.andExpect(jsonPath("$.details.from.expectedAt").isNotEmpty());

		String pin = read(api.view(hana, booking), "$.boarding.pin");
		assertThat(way.results(ride, OnTheWay.event("ARRIVED_AT_STOP", OnTheWay.stop(1)),
				OnTheWay.board(booking, "PIN", pin)))
			.containsOnly("APPLIED");
		open(token).andExpect(jsonPath("$.state").value("ON_BOARD"));

		assertThat(way.results(ride, OnTheWay.paid(booking, way.payable(booking)),
				OnTheWay.event("DROPPED_OFF", OnTheWay.about(booking))))
			.containsOnly("APPLIED");
		// The ride goes on, but nobody follows the vehicle after Hana has left it.
		open(token).andExpect(jsonPath("$.state").value("ARRIVED"))
			.andExpect(jsonPath("$.endedAt").isNotEmpty())
			.andExpect(jsonPath("$.details").doesNotExist());
		refused(newLink(hana, booking), 409, "INVALID_STATE");
	}

	@Test
	void endsWhenThePassengerStopsSharingWhenItExpiresAndWhenTheTripIsCancelled() throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, ride, 0, 2, 1);
		String first = share(hana, booking);
		String second = share(hana, booking);
		sharing(hana, booking).andExpect(jsonPath("$.activeLinks").value(2));

		api.send(hana, delete(path(booking)), "").andExpect(status().isNoContent());
		refused(open(first), 404, "NOT_FOUND");
		refused(open(second), 404, "NOT_FOUND");
		sharing(hana, booking).andExpect(jsonPath("$.activeLinks").value(0));

		String third = share(hana, booking);
		db.execute("UPDATE safety.trip_share_links SET created_at = now() - interval '2 hours', "
				+ "expires_at = now() - interval '1 second' WHERE booking_id = ? AND revoked_at IS NULL", booking);
		refused(open(third), 404, "NOT_FOUND");

		String fourth = share(hana, booking);
		api.cancel(hana, booking, api.token(hana, booking)).andExpect(status().isOk());
		open(fourth).andExpect(jsonPath("$.state").value("ENDED")).andExpect(jsonPath("$.details").doesNotExist());
	}

	@Test
	void onlyThePassengerSharesAndTheLinkIsStoredAsAHash() throws Exception {
		Published ride = way.today(2);
		Passenger hana = api.passenger();
		Passenger other = api.passenger();
		UUID booking = api.booked(hana, ride, 0, 2, 1);
		refused(newLink(other, booking), 404, "NOT_FOUND");
		refused(sharing(other, booking), 404, "NOT_FOUND");
		refused(api.send(other, delete(path(booking)), ""), 404, "NOT_FOUND");

		String token = share(hana, booking);
		assertThat(db.fetchValue("SELECT count(*) FROM safety.trip_share_links l WHERE booking_id = ? "
				+ "AND l::text LIKE '%' || ? || '%'", booking, token)).isEqualTo(0L);
		// The planned end of the trip and 12 hours.
		assertThat(db.fetchValue("SELECT count(*) FROM safety.trip_share_links l JOIN booking.bookings b "
				+ "ON b.id = l.booking_id WHERE b.id = ? AND l.expires_at = b.dropoff_at + interval '12 hours'", booking))
			.isEqualTo(1L);

		refused(open("nothing"), 404, "NOT_FOUND");
		refused(open("A".repeat(43)), 404, "NOT_FOUND");
	}

	/** Its pages ask the API from the browser; nobody else's may, and nothing else may be asked that way. */
	@Test
	void onlyTheWebsiteMayReadItFromABrowser() throws Exception {
		Passenger hana = api.passenger();
		String token = share(hana, api.booked(hana, way.today(2), 0, 2, 1));
		mvc.perform(get("/public/v1/trip-shares/" + token).header(HttpHeaders.ORIGIN, "http://localhost:3101"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:3101"));
		mvc.perform(get("/public/v1/trip-shares/" + token).header(HttpHeaders.ORIGIN, "https://evil.example"))
			.andExpect(status().isForbidden());
		mvc.perform(get("/v1/app-config").header(HttpHeaders.ORIGIN, "http://localhost:3101"))
			.andExpect(header().doesNotExist(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN));
	}

	@Test
	void aTripHasTenLinksAtMost() throws Exception {
		Passenger hana = api.passenger();
		UUID booking = api.booked(hana, way.today(2), 0, 2, 1);
		for (int i = 0; i < 10; i++) {
			share(hana, booking);
		}
		refused(newLink(hana, booking), 409, "INVALID_STATE");
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private static String path(UUID booking) {
		return "/v1/bookings/" + booking + "/share-links";
	}

	private ResultActions newLink(Passenger passenger, UUID booking) throws Exception {
		return api.send(passenger, post(path(booking)), "");
	}

	private String share(Passenger passenger, UUID booking) throws Exception {
		String url = JsonPath.read(body(newLink(passenger, booking).andExpect(status().isCreated())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))), "$.url");
		assertThat(url).matches("http://localhost:3101/t/[A-Za-z0-9_-]{43}");
		return url.substring(url.lastIndexOf('/') + 1);
	}

	private ResultActions sharing(Passenger passenger, UUID booking) throws Exception {
		return api.send(passenger, get(path(booking)), "");
	}

	private ResultActions open(String token) throws Exception {
		return mvc.perform(get("/public/v1/trip-shares/" + token));
	}

	private void leaves(Published ride) throws Exception {
		way.shouldHaveLeft(ride, Duration.ofMinutes(5));
		for (String step : new String[] { "ready", "start" }) {
			api.send(OnTheWay.driver(ride), post("/v1/driver/rides/" + ride.id() + "/" + step)
				.header("Idempotency-Key", UUID.randomUUID().toString()), "{}").andExpect(status().isOk());
		}
	}

	private void drivesAt(Published ride, double stops) throws Exception {
		api.send(OnTheWay.driver(ride), post("/v1/driver/locations"), """
				{"rideId":"%s","points":[{"lat":9.01,"lng":%s,"recordedAt":"%s"}]}""".formatted(ride.id(),
				38.7 + stops * 0.02, Instant.now()))
			.andExpect(status().isNoContent());
	}

}
