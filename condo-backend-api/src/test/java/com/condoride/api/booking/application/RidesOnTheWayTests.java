package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Rides on their way in search, ride details and timeline (API specification §3.2, §3.2.1), compared with what a quote
 * says at the same moment: the three must never disagree.
 */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class RidesOnTheWayTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideRunsStandIn runs;

	private BookingApi api;

	private OnTheWay way;

	private Passenger hana;

	/** 3 seats, 5 stops: stop 0 is behind it, stop 1 is 5 minutes away, the others 10 minutes each. */
	private Published ride;

	@BeforeEach
	void setUp() throws Exception {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, runs);
		hana = api.passenger();
		ride = apart(way.underWay(3));
	}

	/** The fixtures put all routes in the same streets; a search must find only this test's rides. */
	private Published apart(Published moved) {
		double lat = ThreadLocalRandom.current().nextDouble(1, 14);
		double lng = ThreadLocalRandom.current().nextDouble(20, 60);
		for (int i = 0; i < moved.places().size(); i++) {
			db.execute("UPDATE geo.places SET location = ST_MakePoint(?, ?)::geography WHERE id = ?", lng + i * 0.02, lat,
					moved.places().get(i));
		}
		return moved;
	}

	// ------------------------------------------------------------------------------------------------ search

	@Test
	void aRideOnItsWayIsAResultWithItsEstimates() throws Exception {
		String result = body(search(hana, criteria(2, 4, 2, null), null).andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].candidateType").value("EN_ROUTE_RIDE"))
			.andExpect(jsonPath("$.items[0].rideId").value(ride.id().toString()))
			.andExpect(jsonPath("$.items[0].enRoute.waitingTimeMinutes").value(14))
			.andExpect(jsonPath("$.items[0].enRoute.stopsAway").value(2))
			.andExpect(jsonPath("$.items[0].seatsAvailable").value(3))
			.andExpect(jsonPath("$.items[0].tabs", contains("NEW", "ON_THE_WAY", "AVAILABLE_SEATS")))
			// Roughly, as in its details: the exact one is for people on the ride.
			.andExpect(jsonPath("$.items[0].position.lat").value(9.01))
			.andExpect(jsonPath("$.items[0].position.lng").value(38.7)));
		Instant pickup = Instant.parse(JsonPath.read(result, "$.items[0].pickup.at"));
		assertThat(pickup).isEqualTo(Instant.parse(JsonPath.read(result, "$.items[0].enRoute.estimatedPickupAt")))
			.isBetween(Instant.now().plus(Duration.ofMinutes(14)), Instant.now().plus(Duration.ofMinutes(15)));
		assertThat(Instant.parse(JsonPath.read(result, "$.items[0].dropoff.at")))
			.isEqualTo(pickup.plus(Duration.ofMinutes(20)));
		// The fare is the planned one, as in the quote.
		int payable = read(api.quote(hana, ride, 2, 4, 2).andExpect(status().isCreated()), "$.payable.amountMinor");
		assertThat(JsonPath.<Integer>read(result, "$.items[0].total.amountMinor")).isEqualTo(payable);

		for (String tab : List.of("ON_THE_WAY", "AVAILABLE_SEATS", "NEW")) {
			assertThat(found(hana, criteria(2, 4, 1, null), tab)).as(tab).containsExactly(ride.id());
		}
		for (String tab : List.of("DEPARTING_SOON", "SCHEDULED")) {
			assertThat(found(hana, criteria(2, 4, 1, null), tab)).as(tab).isEmpty();
		}
		db.execute("UPDATE ride.rides SET published_at = now() - interval '13 hours' WHERE id = ?", ride.id());
		assertThat(found(hana, criteria(2, 4, 1, null), "NEW")).isEmpty();
		search(hana, criteria(2, 4, 1, null), null)
			.andExpect(jsonPath("$.items[0].tabs", contains("ON_THE_WAY", "AVAILABLE_SEATS")));
	}

	@Test
	void searchDetailsAndQuoteAgreeAboutWhatCanBeReached() throws Exception {
		agree(hana, 1, 4, 1, null, "201");
		agree(hana, 0, 4, 1, "NOT_REACHABLE", "409 PICKUP_NOT_REACHABLE");

		runs.at(ride.id(), 1, Duration.ofSeconds(170));
		agree(hana, 1, 4, 1, "NOT_REACHABLE", "409 PICKUP_NOT_REACHABLE");
		agree(hana, 2, 4, 1, null, "201");
		runs.at(ride.id(), 1, Duration.ofSeconds(190));
		agree(hana, 1, 4, 1, null, "201");

		runs.at(ride.id(), 3, Duration.ofMinutes(5));
		agree(hana, 2, 4, 1, "NOT_REACHABLE", "409 PICKUP_NOT_REACHABLE");
		agree(hana, 3, 4, 1, null, "201");

		runs.silent(ride.id());
		agree(hana, 3, 4, 1, "NOT_REACHABLE", "409 PICKUP_NOT_REACHABLE");
		runs.at(ride.id(), 1, Duration.ofMinutes(5));
		// Marked as left after the position was read: the stored mark decides.
		db.execute("UPDATE ride.ride_stops SET departed_at = now() WHERE ride_id = ? AND seq = 2", ride.id());
		agree(hana, 1, 4, 1, "NOT_REACHABLE", "409 PICKUP_NOT_REACHABLE");
		agree(hana, 3, 4, 1, null, "201");
	}

	@Test
	void searchDetailsAndQuoteAgreeAboutSeatsAndValidity() throws Exception {
		Passenger other = api.passenger();
		UUID asked = api.booked(other, ride, 2, 3, 2);
		agree(hana, 1, 4, 2, "FULL", "409 SEATS_UNAVAILABLE");
		agree(hana, 1, 4, 1, null, "201");
		agree(hana, 3, 4, 3, null, "201");
		agree(OnTheWay.driver(ride), 1, 4, 1, "OWN_RIDE", "409 RIDE_NOT_BOOKABLE");

		// Asked, and taken back: this ride is over for that passenger, but not for others.
		agree(other, 3, 4, 1, "ALREADY_ASKED", "409 DUPLICATE_ACTIVE_BOOKING");
		api.cancel(other, asked, api.token(other, asked)).andExpect(status().isOk());
		agree(other, 3, 4, 1, "ALREADY_ASKED", "409 JOIN_REQUEST_CLOSED");
		agree(hana, 1, 4, 3, null, "201");

		db.execute("UPDATE geo.routes SET status = 'PAUSED' WHERE id = ?", ride.routeId());
		agree(hana, 1, 4, 1, "NOT_AVAILABLE", "409 RIDE_NOT_BOOKABLE");
		db.execute("UPDATE geo.routes SET status = 'ACTIVE' WHERE id = ?", ride.routeId());
		db.execute("UPDATE ride.rides SET en_route_booking_enabled = false WHERE id = ?", ride.id());
		agree(hana, 1, 4, 1, "NOT_AVAILABLE", "409 RIDE_NOT_BOOKABLE");
		db.execute("UPDATE ride.rides SET en_route_booking_enabled = true WHERE id = ?", ride.id());
		agree(hana, 1, 4, 1, null, "201");
		try {
			new RuleChanges(mvc, db, tokens).change("joining", 1,
					Map.of("allowed", 0, "driverResponseSeconds", 120, "minPickupLeadSeconds", 180));
			agree(hana, 1, 4, 1, "NOT_AVAILABLE", "409 RIDE_NOT_BOOKABLE");
		}
		finally {
			RuleChanges.forget(db);
		}
		db.execute("UPDATE driver.driver_profiles SET verification_status = 'SUSPENDED', suspension_reason = 'x' "
				+ "WHERE user_id = ?", ride.driverId());
		agree(hana, 1, 4, 1, "NOT_AVAILABLE", "409 RIDE_NOT_BOOKABLE");
	}

	/** Offline stops new requests to join. What was asked before is answered, and rides to come stay bookable. */
	@Test
	void aDriverWhoIsOfflineIsAskedByNobodyNew() throws Exception {
		Passenger driver = OnTheWay.driver(ride);
		Passenger early = api.passenger();
		UUID asked = api.booked(early, ride, 2, 3, 1);
		Published later = api.rides.another(ride, Instant.now().plus(Duration.ofDays(1)), 3);
		online(driver, null).andExpect(jsonPath("$.online").value(true));

		for (int i = 0; i < 2; i++) {
			online(driver, false).andExpect(status().isOk()).andExpect(jsonPath("$.online").value(false));
		}
		online(driver, null).andExpect(jsonPath("$.online").value(false));
		agree(hana, 1, 4, 1, "NOT_AVAILABLE", "409 RIDE_NOT_BOOKABLE");
		assertThat(found(hana, criteria(1, 4, 1, null), null)).doesNotContain(ride.id());
		way.accept(ride, asked).andExpect(status().isOk());
		api.quote(hana, later, 1, 4, 1).andExpect(status().isCreated());

		online(driver, true).andExpect(status().isOk()).andExpect(jsonPath("$.online").value(true));
		agree(hana, 1, 4, 1, null, "201");
	}

	/** Shown the ride, but the driver goes offline before the request is sent. */
	@Test
	void aPriceShownBeforeDoesNotReachADriverWhoWentOffline() throws Exception {
		String quote = api.quoted(hana, ride, 1, 4, 1);
		online(OnTheWay.driver(ride), false);
		assertThat(outcome(api.book(hana, quote))).isEqualTo("409 RIDE_NOT_BOOKABLE");
	}

	@Test
	void onlyDriversHaveTheSwitch() throws Exception {
		online(hana, null).andExpect(status().isForbidden());
		online(hana, false).andExpect(status().isForbidden());
		refused(api.send(OnTheWay.driver(ride), put("/v1/driver/availability"), "{}"), 400, "VALIDATION_FAILED");
	}

	/** @param online what to set, or {@code null} to ask */
	private ResultActions online(Passenger driver, Boolean online) throws Exception {
		return online == null ? api.send(driver, get("/v1/driver/availability"), "")
				: api.send(driver, put("/v1/driver/availability"), "{\"online\":" + online + "}");
	}

	/** Somebody who booked before the start is on the ride already. */
	@Test
	void aRideTheCallerIsOnIsNoResult() throws Exception {
		Published soon = way.today(3);
		api.booked(hana, soon, 1, 4, 1);
		way.leave(soon);
		ride = apart(soon);
		agree(hana, 1, 4, 1, "ALREADY_ASKED", "409 DUPLICATE_ACTIVE_BOOKING");
		agree(api.passenger(), 1, 4, 1, null, "201");
	}

	@Test
	void theWindowIsComparedWithTheEstimates() throws Exception {
		Instant pickup = Instant
			.parse(read(search(hana, criteria(2, 4, 1, null), null), "$.items[0].pickup.at"));
		Instant dropoff = pickup.plus(Duration.ofMinutes(20));
		assertThat(within(pickup, pickup.plusSeconds(60), "LEAVE_AFTER")).hasSize(1);
		assertThat(within(pickup.plusMillis(1), pickup.plusSeconds(60), "LEAVE_AFTER")).isEmpty();
		assertThat(within(pickup.minusSeconds(60), pickup, "AROUND")).hasSize(1);
		assertThat(within(pickup.minusSeconds(60), pickup.minusMillis(1), "AROUND")).isEmpty();
		assertThat(within(dropoff.minusSeconds(60), dropoff, "ARRIVE_BY")).hasSize(1);
		assertThat(within(dropoff.minusSeconds(60), dropoff.minusMillis(1), "ARRIVE_BY")).isEmpty();
		// The plan is 5 minutes earlier than the estimate at every stop, and does not count.
		assertThat(within(pickup.minusSeconds(360), pickup.minusSeconds(240), "AROUND")).isEmpty();

		search(hana, criteria(2, 4, 1, null), "ON_THE_WAY").andExpect(jsonPath("$.emptyState").doesNotExist());
		Instant tomorrow = Instant.now().plus(Duration.ofDays(1));
		search(hana, criteria(2, 4, 1, window(tomorrow, tomorrow.plusSeconds(60), "AROUND")), "ON_THE_WAY")
			.andExpect(jsonPath("$.emptyState.actions", contains("CREATE_ROUTE_ALERT", "WIDEN_WINDOW", "INCREASE_WALK")));
		search(hana, criteria(4, 2, 1, null), "ON_THE_WAY").andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.emptyState.actions", contains("CREATE_ROUTE_ALERT", "INCREASE_WALK")));
	}

	/** Two rides on their way and two that leave later, in one order over all pages. */
	@Test
	void pagesHoldRidesOnTheirWayAndLaterOnes() throws Exception {
		List<UUID> all = new ArrayList<>(List.of(ride.id()));
		for (int i = 0; i < 3; i++) {
			Published more = onSameStops(way.today(3));
			if (i == 0) {
				way.leave(more);
			}
			all.add(more.id());
		}
		String criteria = criteria(2, 4, 1, null);
		String first = body(page(criteria, null, 1, null));
		List<UUID> seen = new ArrayList<>(ids(first));
		String next = JsonPath.read(first, "$.nextCursor");
		while (next != null) {
			String page = body(page(criteria, null, 1, next).andExpect(status().isOk()));
			assertThat(JsonPath.<String>read(page, "$.searchId")).isEqualTo(JsonPath.read(first, "$.searchId"));
			seen.addAll(ids(page));
			next = page.contains("nextCursor") ? JsonPath.read(page, "$.nextCursor") : null;
		}
		assertThat(seen).containsExactlyInAnyOrderElementsOf(all).doesNotHaveDuplicates();
	}

	/** Between two pages a ride starts, and another one cannot be joined any more. */
	@Test
	void laterPagesFollowWhatHappensOnTheRoad() throws Exception {
		Published second = onSameStops(way.today(3));
		Published third = onSameStops(way.today(3));
		String criteria = criteria(2, 4, 1, null);
		String everything = body(page(criteria, null, 1, null));
		String scheduled = body(page(criteria, "SCHEDULED", 1, null));
		assertThat(ids(everything)).containsExactly(ride.id());
		UUID shown = ids(scheduled).getFirst();
		Published waiting = shown.equals(second.id()) ? third : second;

		way.leave(waiting);
		List<UUID> rest = ids(body(page(criteria, null, 5, JsonPath.read(everything, "$.nextCursor"))));
		assertThat(rest).containsExactlyInAnyOrder(second.id(), third.id());
		// It is not a scheduled ride any more.
		page(criteria, "SCHEDULED", 5, JsonPath.read(scheduled, "$.nextCursor"))
			.andExpect(jsonPath("$.items.length()").value(0));
		runs.silent(waiting.id());
		assertThat(ids(body(page(criteria, null, 5, JsonPath.read(everything, "$.nextCursor")))))
			.containsExactly(shown);
	}

	// ------------------------------------------------------------------------------------------------ details

	@Test
	void detailsShowRoughlyWhereARideIsWhileItCanBeJoined() throws Exception {
		// Without a section: the next stop where it can be joined.
		details(hana, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.candidateType").value("EN_ROUTE_RIDE"))
			.andExpect(jsonPath("$.status").value("IN_PROGRESS"))
			.andExpect(jsonPath("$.bookable").value(true))
			.andExpect(jsonPath("$.needsDriverApproval").value(true))
			.andExpect(jsonPath("$.pickup.seq").value(1))
			.andExpect(jsonPath("$.dropoff.seq").value(4))
			.andExpect(jsonPath("$.enRoute.stopsAway").value(1))
			.andExpect(jsonPath("$.enRoute.waitingTimeMinutes").value(4))
			.andExpect(jsonPath("$.tabs", contains("NEW", "ON_THE_WAY", "AVAILABLE_SEATS")))
			.andExpect(jsonPath("$.position.lat").value(9.01))
			.andExpect(jsonPath("$.position.lng").value(38.7))
			.andExpect(jsonPath("$.position.recordedAt").doesNotExist());
		runs.at(ride.id(), 2, Duration.ofMinutes(5));
		details(hana, "").andExpect(jsonPath("$.pickup.seq").value(2));

		for (Passenger somebody : List.of(hana, OnTheWay.driver(ride))) {
			if (somebody.equals(hana)) {
				runs.silent(ride.id());
			}
			details(somebody, "").andExpect(jsonPath("$.bookable").value(false))
				.andExpect(jsonPath("$.needsDriverApproval").value(false))
				.andExpect(jsonPath("$.enRoute").doesNotExist())
				.andExpect(jsonPath("$.tabs.length()").value(0))
				.andExpect(jsonPath("$.position").doesNotExist())
				.andExpect(jsonPath("$.pickup.seq").value(0));
			runs.at(ride.id(), 2, Duration.ofMinutes(5));
		}
	}

	@Test
	void aRideThatDepartsHasNoConditionAnyMore() throws Exception {
		db.execute("UPDATE ride.rides SET departure_commitment = 'CONDITIONAL', min_passengers = 3, "
				+ "conditional_deadline_at = departure_at - interval '30 minutes' WHERE id = ?", ride.id());
		search(hana, criteria(2, 4, 3, null), null).andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].departureCommitment").value("CONDITIONAL"))
			.andExpect(jsonPath("$.items[0].conditionalDeparture").doesNotExist())
			.andExpect(jsonPath("$.items[0].reasons", contains("PICKUP_IN_WINDOW")));
		details(hana, "").andExpect(jsonPath("$.conditionalDeparture").doesNotExist());
	}

	// ------------------------------------------------------------------------------------------------ timeline

	@Test
	void theTimelineMarksRidesThatCanBeJoinedLater() throws Exception {
		timeline(hana, "").andExpect(status().isOk())
			.andExpect(jsonPath("$[*].rideId", contains(ride.id().toString())))
			.andExpect(jsonPath("$[0].onTheWay").value(true))
			.andExpect(jsonPath("$[0].enRoute.waitingTimeMinutes").isNumber())
			.andExpect(jsonPath("$[0].pickup.seq").value(org.hamcrest.Matchers.greaterThan(0)))
			.andExpect(jsonPath("$[0].seatsAvailable").value(3));
		String card = timeline(hana, "").andReturn().getResponse().getContentAsString();
		// The same section, estimate, fare and place on the map as on the ride's own screen.
		for (String member : java.util.List.of("pickup.seq", "dropoff.seq", "farePerSeat.amountMinor", "position.lat",
				"position.lng", "enRoute.stopsAway")) {
			details(hana, "").andExpect(jsonPath("$." + member)
				.value((Object) com.jayway.jsonpath.JsonPath.read(card, "$[0]." + member)));
		}
		timeline(hana, "?from=" + java.time.LocalDate.now(java.time.ZoneId.of("Africa/Addis_Ababa")).plusDays(1))
			.andExpect(jsonPath("$.length()").value(0));
		timeline(OnTheWay.driver(ride), "").andExpect(jsonPath("$.length()").value(0));

		// The seats behind the vehicle do not count, and one free section is enough.
		db.execute("UPDATE ride.ride_segments SET seats_reserved = 3 WHERE ride_id = ? AND seq = 0", ride.id());
		timeline(hana, "").andExpect(jsonPath("$[0].seatsAvailable").value(3));
		db.execute("UPDATE ride.ride_segments SET seats_reserved = 3 WHERE ride_id = ? AND seq IN (1, 2)", ride.id());
		timeline(hana, "").andExpect(jsonPath("$[0].pickup.seq").value(3))
			.andExpect(jsonPath("$[0].seatsAvailable").value(3));
		db.execute("UPDATE ride.ride_segments SET seats_reserved = 3 WHERE ride_id = ? AND seq = 3", ride.id());
		timeline(hana, "").andExpect(jsonPath("$.length()").value(0));
		db.execute("UPDATE ride.ride_segments SET seats_reserved = 0 WHERE ride_id = ?", ride.id());

		runs.at(ride.id(), 4, Duration.ofMinutes(5));
		timeline(hana, "").andExpect(jsonPath("$.length()").value(0));
		runs.at(ride.id(), 3, Duration.ofMinutes(5));
		timeline(hana, "").andExpect(jsonPath("$.length()").value(1));
		runs.silent(ride.id());
		timeline(hana, "").andExpect(jsonPath("$.length()").value(0));
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** @param reason {@code null} when it can be joined */
	private void agree(Passenger passenger, int from, int to, int seats, String reason, String quote) throws Exception {
		String section = from + "-" + to;
		assertThat(outcome(api.quote(passenger, ride, from, to, seats))).as("quote " + section).isEqualTo(quote);
		assertThat(found(passenger, criteria(from, to, seats, null), null)).as("search " + section)
			.hasSize(reason == null ? 1 : 0);
		ResultActions details = details(passenger, "?pickupPlaceId=" + ride.places().get(from) + "&dropoffPlaceId="
				+ ride.places().get(to) + "&seats=" + seats).andExpect(status().isOk())
			.andExpect(jsonPath("$.bookable").value(reason == null));
		if (reason == null) {
			details.andExpect(jsonPath("$.notBookableReason").doesNotExist()).andExpect(jsonPath("$.position").exists());
		}
		else {
			details.andExpect(jsonPath("$.notBookableReason").value(reason)).andExpect(jsonPath("$.position").doesNotExist());
		}
	}

	/** Makes a ride of another route stop where {@link #ride} does. */
	private Published onSameStops(Published other) {
		for (int i = 0; i < other.places().size(); i++) {
			db.execute("UPDATE geo.places SET location = (SELECT location FROM geo.places WHERE id = ?) WHERE id = ?",
					ride.places().get(i), other.places().get(i));
		}
		return other;
	}

	private String criteria(int from, int to, int seats, String member) {
		return "{\"origin\":{\"placeId\":\"%s\"},\"destination\":{\"placeId\":\"%s\"},\"seats\":%d%s}".formatted(
				ride.places().get(from), ride.places().get(to), seats, member == null ? "" : "," + member);
	}

	private static String window(Instant start, Instant end, String semantics) {
		return "\"window\":{\"start\":\"%s\",\"end\":\"%s\",\"semantics\":\"%s\"}".formatted(start, end, semantics);
	}

	private List<UUID> within(Instant start, Instant end, String semantics) throws Exception {
		return found(hana, criteria(2, 4, 1, window(start, end, semantics)), null);
	}

	private ResultActions search(Passenger passenger, String criteria, String tab) throws Exception {
		return send(passenger, criteria, tab, "").andExpect(status().isOk());
	}

	private ResultActions page(String criteria, String tab, int limit, String cursor) throws Exception {
		return send(hana, criteria, tab,
				",\"limit\":" + limit + (cursor == null ? "" : ",\"cursor\":\"" + cursor + "\""));
	}

	private ResultActions send(Passenger passenger, String criteria, String tab, String more) throws Exception {
		return api.send(passenger, post("/v1/rides/search"),
				"{\"criteria\":" + criteria + (tab == null ? "" : ",\"tab\":\"" + tab + "\"") + more + "}");
	}

	private List<UUID> found(Passenger passenger, String criteria, String tab) throws Exception {
		return ids(body(search(passenger, criteria, tab)));
	}

	private static List<UUID> ids(String page) {
		return JsonPath.<List<String>>read(page, "$.items[*].rideId").stream().map(UUID::fromString).toList();
	}

	private ResultActions details(Passenger passenger, String query) throws Exception {
		return api.send(passenger, get("/v1/rides/" + ride.id() + query), "");
	}

	private ResultActions timeline(Passenger passenger, String query) throws Exception {
		return api.send(passenger, get("/v1/routes/" + ride.routeId() + "/timeline" + query), "");
	}

}
