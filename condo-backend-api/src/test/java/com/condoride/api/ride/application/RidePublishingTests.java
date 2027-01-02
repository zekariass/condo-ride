package com.condoride.api.ride.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.StaffTokens;
import com.condoride.api.driver.application.DriverEvents.DriverStatusChanged;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.payment.application.PaymentRounds;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.ride.application.RideFixtures.addis;
import static com.condoride.api.ride.application.RideFixtures.body;
import static com.condoride.api.ride.application.RideFixtures.draft;
import static com.condoride.api.ride.application.RideFixtures.location;
import static com.condoride.api.ride.application.RideFixtures.locations;
import static com.condoride.api.ride.application.RideFixtures.morning;
import static com.condoride.api.ride.application.RideFixtures.ride;
import static com.condoride.api.ride.application.RideFixtures.today;
import static com.condoride.api.ride.application.RideFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Estimating, publishing, reading and cancelling single rides (API specification §2.5, §3.10). */
@IntegrationTest
class RidePublishingTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideEventProbe events;

	@Autowired
	ApplicationEventPublisher publisher;

	@Autowired
	TransactionTemplate tx;

	private RideFixtures fixtures;

	private Driver driver;

	private Route route;

	@BeforeEach
	void setUp() {
		fixtures = new RideFixtures(mvc, db, tokens);
		driver = fixtures.driver();
		route = fixtures.route();
	}

	// ------------------------------------------------------------------------------------------------ estimate

	@Test
	void anEstimateShowsTimesFaresAndEarningsAndStoresNothing() throws Exception {
		Instant departure = morning(2);
		String estimate = body(fixtures.as(driver, post("/v1/driver/earnings/estimate"), draft(driver, route, departure, 4))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.stops.length()").value(5))
			.andExpect(jsonPath("$.stops[0].plannedDepartureAt").value(departure.toString()))
			.andExpect(jsonPath("$.stops[1].plannedArrivalAt").value(departure.plusSeconds(600).toString()))
			.andExpect(jsonPath("$.stops[1].nameAm").value("ፌርማታ 1"))
			.andExpect(jsonPath("$.stops[0].pickup").value(true))
			.andExpect(jsonPath("$.stops[0].dropoff").value(false))
			.andExpect(jsonPath("$.stops[4].pickup").value(false))
			.andExpect(jsonPath("$.arrivalAt").value(departure.plusSeconds(RideFixtures.DURATION_S).toString()))
			// 4 + 3 + 2 + 1 forward pairs
			.andExpect(jsonPath("$.sections.length()").value(10)));

		int perSeat = JsonPath.read(estimate, "$.farePerSeatFullRoute.amountMinor");
		int fares = JsonPath.read(estimate, "$.fullOccupancy.passengerFares.amountMinor");
		int commission = JsonPath.read(estimate, "$.fullOccupancy.commission.amountMinor");
		int net = JsonPath.read(estimate, "$.fullOccupancy.driverNet.amountMinor");
		assertThat(perSeat).isPositive();
		assertThat(fares).isEqualTo(4 * perSeat).isEqualTo(commission + net);
		List<Integer> fullRoute = JsonPath.read(estimate, "$.sections[?(@.fromPlaceId == '" + route.places().getFirst()
				+ "' && @.toPlaceId == '" + route.places().getLast() + "')].farePerSeat.amountMinor");
		assertThat(fullRoute).containsExactly(perSeat);
		assertThat(db.fetchCount(org.jooq.impl.DSL.table("ride.rides"),
				org.jooq.impl.DSL.condition("driver_id = ?", driver.id()))).isZero();
	}

	@Test
	void anEstimatePricesOnlyTheChosenStops() throws Exception {
		List<UUID> places = route.places();
		String chosen = with(draft(driver, route, morning(2), 2), locations(location(places.get(3), false, true, false),
				location(places.get(1), true, false, true), location(places.get(2), true, false, false)));
		fixtures.as(driver, post("/v1/driver/earnings/estimate"), chosen)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.stops.length()").value(5))
			.andExpect(jsonPath("$.stops[0].pickup").value(false))
			.andExpect(jsonPath("$.stops[4].dropoff").value(false))
			.andExpect(jsonPath("$.sections.length()").value(2))
			.andExpect(jsonPath("$.sections[*].toPlaceId", Matchers.everyItem(Matchers.is(places.get(3).toString()))));
	}

	// ------------------------------------------------------------------------------------------------ publish

	@Test
	void publishingCreatesStopsSegmentsHistoryAndAnEvent() throws Exception {
		Instant departure = morning(2);
		UUID id = published(ride(driver, route, departure, 3));

		fixtures.as(driver, get("/v1/driver/rides/" + id), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PUBLISHED"))
			.andExpect(jsonPath("$.route.id").value(route.id().toString()))
			.andExpect(jsonPath("$.route.directionType").value("OUTBOUND"))
			.andExpect(jsonPath("$.routeVersionId").value(route.versionId().toString()))
			.andExpect(jsonPath("$.vehicle.categoryCode").value("CAR"))
			.andExpect(jsonPath("$.vehicle.plate").value(Matchers.startsWith("3 AA ")))
			.andExpect(jsonPath("$.departureAt").value(departure.toString()))
			.andExpect(jsonPath("$.bookingCutoffAt").value(departure.minusSeconds(600).toString()))
			.andExpect(jsonPath("$.seatsTotal").value(3))
			.andExpect(jsonPath("$.seatsBooked").value(0))
			.andExpect(jsonPath("$.stops.length()").value(5))
			.andExpect(jsonPath("$.segments.length()").value(4))
			.andExpect(jsonPath("$.segments[0].startSeq").value(0))
			.andExpect(jsonPath("$.segments[3].endSeq").value(4))
			.andExpect(jsonPath("$.segments[*].capacitySeats", Matchers.everyItem(Matchers.is(3))))
			.andExpect(jsonPath("$.paymentMethods", Matchers.contains("CASH")))
			.andExpect(jsonPath("$.enRouteBookingEnabled").value(true))
			.andExpect(jsonPath("$.blockPickupEnabled").value(false))
			.andExpect(jsonPath("$.departureCommitment").value("GUARANTEED"))
			.andExpect(jsonPath("$.farePerSeatFullRoute.currency").value("ETB"))
			.andExpect(jsonPath("$.publishedAt").exists())
			.andExpect(jsonPath("$.scheduleId").doesNotExist())
			.andExpect(jsonPath("$.minimumPassengers").doesNotExist())
			.andExpect(jsonPath("$.cancelReason").doesNotExist());

		assertThat(history(id)).containsExactly("null>PUBLISHED DRIVER");
		await(() -> events.published(id).size() == 1);
	}

	@Test
	void theSameKeyPublishesOnce() throws Exception {
		String key = UUID.randomUUID().toString();
		String request = ride(driver, route, morning(2), 3);
		List<String> ids = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			ids.add(JsonPath.read(body(mvc
				.perform(post("/v1/driver/rides").header(HttpHeaders.AUTHORIZATION, driver.bearer())
					.header("Idempotency-Key", key)
					.contentType(MediaType.APPLICATION_JSON)
					.content(request))
				.andExpect(status().isCreated())), "$.id"));
		}
		assertThat(ids.get(0)).isEqualTo(ids.get(1));
		mvc.perform(post("/v1/driver/rides").header(HttpHeaders.AUTHORIZATION, driver.bearer())
			.contentType(MediaType.APPLICATION_JSON)
			.content(request)).andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
	}

	@Test
	void onlyDriversMayCallTheEndpoints() throws Exception {
		Driver passenger = new Driver(driver.id(), driver.vehicle(),
				"Bearer " + tokens.issueForUser(driver.id(), List.of("PASSENGER")).value());
		refused(fixtures.as(passenger, get("/v1/driver/rides"), ""), 403, "FORBIDDEN");
		refused(fixtures.as(passenger, post("/v1/driver/rides"), ride(driver, route, morning(2), 3)), 403, "FORBIDDEN");
		refused(mvc.perform(get("/v1/driver/rides")), 401, "UNAUTHENTICATED");
	}

	@Test
	void seatsStayWithinTheApprovedCapacity() throws Exception {
		notPublished(ride(driver, route, morning(2), 5), 422, "SEATS_EXCEED_CAPACITY");
		notPublished(ride(driver, route, morning(2), 0), 400, "VALIDATION_FAILED");
	}

	@Test
	void withoutCashNobodyCouldPayWhileOnlineIsOff() throws Exception {
		String draft = draft(driver, route, morning(2), 3);
		for (String methods : List.of("[\"GATEWAY\"]", "[]")) {
			notPublished(with(draft, "\"paymentMethods\":" + methods), 400, "VALIDATION_FAILED")
				.andExpect(jsonPath("$.errors[0].field").value("paymentMethods"));
		}
		PaymentRounds.online(db, true);
		try {
			UUID id = published(with(draft, "\"paymentMethods\":[\"GATEWAY\"]"));
			assertThat(db.fetchValue("SELECT cash_allowed FROM ride.rides WHERE id = ?", id)).isEqualTo(false);
		}
		finally {
			PaymentRounds.online(db, false);
		}
	}

	@Test
	void driverAndVehicleMustBeApprovedWithDocumentsInForceOnTheDepartureDay() throws Exception {
		Instant departure = morning(3);
		fixtures.setExpiry(driver.id(), "DRIVING_LICENCE", today().plusDays(2));
		notEligible(ride(driver, route, departure, 3), "One of your documents");
		// The last valid day counts, up to the last minute in Addis Ababa.
		published(ride(driver, route, addis(today().plusDays(2), "23:50"), 3));
		notEligible(ride(driver, route, addis(today().plusDays(3), "00:00"), 3), "One of your documents");
		fixtures.setExpiry(driver.id(), "DRIVING_LICENCE", today().plusDays(3));
		fixtures.setExpiry(driver.id(), "THIRD_PARTY_INSURANCE", today().plusDays(2));
		notEligible(ride(driver, route, departure, 3), "A document of this vehicle");
		fixtures.setExpiry(driver.id(), "THIRD_PARTY_INSURANCE", today().plusDays(3));

		db.execute("UPDATE fleet.vehicles SET status = 'SUSPENDED', suspension_reason = 'x' WHERE id = ?", driver.vehicle());
		notEligible(ride(driver, route, departure, 3), "This vehicle is not approved");
		db.execute("UPDATE fleet.vehicles SET status = 'APPROVED', suspension_reason = NULL WHERE id = ?", driver.vehicle());

		db.execute("UPDATE driver.driver_profiles SET verification_status = 'SUSPENDED', suspension_reason = 'x' "
				+ "WHERE user_id = ?", driver.id());
		notEligible(ride(driver, route, departure, 3), "Your driver account");
		db.execute("UPDATE driver.driver_profiles SET verification_status = 'APPROVED', suspension_reason = NULL "
				+ "WHERE user_id = ?", driver.id());

		published(ride(driver, route, departure, 3));
	}

	/** A second, valid vehicle does not help the one that is used. */
	@Test
	void theVehicleOfTheRideCounts() throws Exception {
		Driver other = fixtures.driver();
		notEligible(ride(new Driver(driver.id(), other.vehicle(), driver.bearer()), route, morning(2), 3),
				"not one of your vehicles");
		notEligible(ride(new Driver(driver.id(), UUID.randomUUID(), driver.bearer()), route, morning(2), 3),
				"not one of your vehicles");
		UUID minibus = fixtures.vehicle(driver.id(), "MINIBUS", 12);
		notEligible(ride(new Driver(driver.id(), minibus, driver.bearer()), route, morning(2), 3), "kind of vehicle");
		UUID second = fixtures.vehicle(driver.id(), "MINIVAN", 7);
		published(ride(new Driver(driver.id(), second, driver.bearer()), route, morning(2), 7));
	}

	@Test
	void theRouteMustBeActiveAndTheVersionCurrent() throws Exception {
		notPublished(ride(driver, new Route(route.id(), UUID.randomUUID(), route.places()), morning(2), 3), 409,
				"ROUTE_INCOMPATIBLE");
		db.execute("UPDATE geo.routes SET status = 'PAUSED' WHERE id = ?", route.id());
		notPublished(ride(driver, route, morning(2), 3), 409, "ROUTE_INCOMPATIBLE");
		db.execute("UPDATE geo.routes SET status = 'ACTIVE' WHERE id = ?", route.id());
		UUID newer = fixtures.version(route.id(), 2, route.places());
		notPublished(ride(driver, route, morning(2), 3), 409, "ROUTE_INCOMPATIBLE")
			.andExpect(jsonPath("$.detail").value(Matchers.containsString("have changed")));
		published(ride(driver, new Route(route.id(), newer, route.places()), morning(2), 3));
	}

	@Test
	void staffDecideWhenBookingsCloseUnlessTheDriverDoes() throws Exception {
		try {
			new RuleChanges(mvc, db, tokens).change("booking_times", 1, Map.of("cutoffMinutes", 45));
			closes(published(ride(driver, route, morning(2), 3)), morning(2).minusSeconds(45 * 60));
			closes(published(with(ride(driver, route, morning(3), 3), "\"bookingCutoffMinutes\":5")),
					morning(3).minusSeconds(5 * 60));
		}
		finally {
			RuleChanges.forget(db);
		}
	}

	private void closes(UUID ride, Instant at) {
		assertThat(db.resultQuery("SELECT booking_cutoff_at FROM ride.rides WHERE id = ?", ride).fetchOne(0, Instant.class))
			.isEqualTo(at);
	}

	/** Windows are wall-clock time in Addis Ababa: 01:30 there is still the day before in UTC. */
	@Test
	void theDepartureIsInsideTheServiceHours() throws Exception {
		int weekday = today().plusDays(3).getDayOfWeek().getValue();
		fixtures.serviceWindow(route, weekday, "01:00", "02:00");
		notPublished(ride(driver, route, addis(today().plusDays(3), "02:01"), 3), 409, "ROUTE_INCOMPATIBLE");
		notPublished(ride(driver, route, addis(today().plusDays(2), "01:30"), 3), 409, "ROUTE_INCOMPATIBLE");
		published(ride(driver, route, addis(today().plusDays(3), "01:00"), 3));
		published(ride(driver, route, addis(today().plusDays(3), "02:00"), 3));
	}

	@Test
	void theDepartureIsInTheFutureAndWithinThirtyDays() throws Exception {
		notPublished(ride(driver, route, Instant.now().minusSeconds(1), 3), 422, "INVALID_DEPARTURE_POLICY");
		notPublished(ride(driver, route, Instant.now().plus(Duration.ofDays(30)).plusSeconds(60), 3), 422,
				"INVALID_DEPARTURE_POLICY");
		notPublished(ride(driver, route, Instant.MAX, 3), 422, "INVALID_DEPARTURE_POLICY");
		published(ride(driver, route, Instant.now().plus(Duration.ofDays(30)).minusSeconds(60), 3));
		published(ride(driver, route, Instant.now().plusSeconds(60), 3));
	}

	@Test
	void serviceLocationsFollowTheRoute() throws Exception {
		List<UUID> p = route.places();
		String collect = location(p.get(0), true, false, true);
		String drop = location(p.get(4), false, true, false);
		badLocations(locations(), "first collect");
		badLocations(locations(collect, drop, location(UUID.randomUUID(), true, false, false)), "not on this route");
		badLocations(locations(collect, collect, drop), "twice");
		badLocations(locations(location(p.get(0), true, true, true), drop), "does not allow");
		badLocations(locations(collect, location(p.get(4), true, true, false)), "does not allow");
		badLocations(locations(collect, drop, location(p.get(2), false, false, false)), "for every stop");
		badLocations(locations(location(p.get(0), true, false, false), drop), "first collect");
		badLocations(locations(collect, location(p.get(2), false, true, true)), "must allow pickup");
		badLocations(locations(location(p.get(3), true, false, true), location(p.get(1), false, true, false)),
				"after your first collection");
		badLocations(locations(collect), "after your first collection");
		published(with(ride(driver, route, morning(2), 3), locations(drop, collect)));
	}

	@Test
	void aConditionalDepartureNeedsAConditionAndADeadline() throws Exception {
		Instant departure = morning(2);
		String conditional = with(ride(driver, route, departure, 3), "\"departureCommitment\":\"CONDITIONAL\"");
		badPolicy(conditional);
		badPolicy(with(conditional, "\"minimumPassengers\":4"));
		badPolicy(with(conditional, "\"minimumJourneyRevenue\":{\"amountMinor\":0,\"currency\":\"ETB\"}"));
		badPolicy(with(conditional, "\"minimumJourneyRevenue\":{\"amountMinor\":100,\"currency\":\"USD\"}"));
		String two = with(conditional, "\"minimumPassengers\":2");
		badPolicy(with(two, "\"conditionalDeadlineAt\":\"" + departure.plusSeconds(1) + "\""));
		badPolicy(with(two, "\"conditionalDeadlineAt\":\"" + Instant.now().minusSeconds(1) + "\""));
		badPolicy(with(ride(driver, route, departure, 3), "\"minimumPassengers\":2"));

		fixtures.as(driver, post("/v1/driver/rides"),
				with(two, "\"minimumJourneyRevenue\":{\"amountMinor\":18000,\"currency\":\"ETB\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.departureCommitment").value("CONDITIONAL"))
			.andExpect(jsonPath("$.minimumPassengers").value(2))
			.andExpect(jsonPath("$.minimumJourneyRevenue.amountMinor").value(18000))
			.andExpect(jsonPath("$.conditionalDeadlineAt").value(departure.minus(Duration.ofMinutes(30)).toString()));
	}

	@Test
	void theBookingCutoffHasALimit() throws Exception {
		String ride = ride(driver, route, morning(2), 3);
		notPublished(with(ride, "\"bookingCutoffMinutes\":721"), 400, "VALIDATION_FAILED");
		fixtures.as(driver, post("/v1/driver/rides"),
				with(with(ride, "\"bookingCutoffMinutes\":0"), "\"enRouteBookingEnabled\":false,\"blockPickupEnabled\":true"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.bookingCutoffAt").value(morning(2).toString()))
			.andExpect(jsonPath("$.enRouteBookingEnabled").value(false))
			.andExpect(jsonPath("$.blockPickupEnabled").value(true));
	}

	// ------------------------------------------------------------------------------------------------ overlap

	@Test
	void ridesOfOneDriverNeedTheBufferBetweenThem() throws Exception {
		Instant departure = morning(2);
		Instant free = departure.plusSeconds(RideFixtures.DURATION_S).plus(Duration.ofMinutes(15));
		UUID first = published(ride(driver, route, departure, 3));
		notPublished(ride(driver, route, free.minusSeconds(1), 3), 409, "JOURNEY_CONFLICT");
		notPublished(ride(driver, route, departure.minusSeconds(RideFixtures.DURATION_S + 899), 3), 409, "JOURNEY_CONFLICT");
		published(ride(driver, route, free, 3));
		published(ride(driver, route, departure.minusSeconds(RideFixtures.DURATION_S + 900), 3));
		// A cancelled ride no longer blocks its time.
		cancel(driver, first).andExpect(status().isOk());
		published(ride(driver, route, departure, 3));
	}

	@Test
	void aSharedVehicleIsInOnePlaceAtATime() throws Exception {
		Driver second = fixtures.driver();
		fixtures.share(driver.vehicle(), second.id());
		Driver secondInSharedCar = new Driver(second.id(), driver.vehicle(), second.bearer());
		published(ride(driver, route, morning(2), 3));
		notPublished(secondInSharedCar, ride(secondInSharedCar, route, morning(2), 3), 409, "JOURNEY_CONFLICT")
			.andExpect(jsonPath("$.detail").value(Matchers.containsString("This vehicle")));
		assertThat(statusOf(second, ride(second, route, morning(2), 3))).isEqualTo(201);
	}

	@Test
	void simultaneousPublishesOfOneDriverCannotOverlap() throws Exception {
		List<Callable<Integer>> requests = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			// Two vehicles, so only the driver is the same; overlapping but different times.
			UUID vehicle = i % 2 == 0 ? driver.vehicle() : fixtures.vehicle(driver.id(), "CAR", 4);
			String request = ride(new Driver(driver.id(), vehicle, driver.bearer()), route, morning(2).plusSeconds(60 * i), 3);
			requests.add(() -> statusOf(driver, request));
		}
		List<Integer> results = RideFixtures.together(requests);
		assertThat(results).containsOnly(201, 409);
		assertThat(results.stream().filter(code -> code == 201)).hasSize(1);
	}

	@Test
	void simultaneousPublishesOfOneVehicleCannotOverlap() throws Exception {
		List<Callable<Integer>> requests = new ArrayList<>();
		for (int i = 0; i < 8; i++) {
			Driver other = fixtures.driver();
			fixtures.share(driver.vehicle(), other.id());
			String request = ride(new Driver(other.id(), driver.vehicle(), other.bearer()), route, morning(2), 3);
			requests.add(() -> statusOf(other, request));
		}
		List<Integer> results = RideFixtures.together(requests);
		assertThat(results).containsOnly(201, 409);
		assertThat(results.stream().filter(code -> code == 201)).hasSize(1);
	}

	// ------------------------------------------------------------------------------------------------ lists

	@Test
	void listsAreSortedAndPaged() throws Exception {
		List<String> ids = new ArrayList<>();
		for (int day = 5; day >= 1; day--) {
			ids.addFirst(published(ride(driver, route, morning(day), 3)).toString());
		}
		String first = body(fixtures.as(driver, get("/v1/driver/rides?scope=upcoming&limit=3"), "").andExpect(status().isOk()));
		assertThat(JsonPath.<List<String>>read(first, "$.items[*].id")).isEqualTo(ids.subList(0, 3));
		String cursor = JsonPath.read(first, "$.nextCursor");
		String second = body(fixtures.as(driver, get("/v1/driver/rides?limit=3&cursor=" + cursor), "").andExpect(status().isOk())
			.andExpect(jsonPath("$.nextCursor").doesNotExist()));
		assertThat(JsonPath.<List<String>>read(second, "$.items[*].id")).isEqualTo(ids.subList(3, 5));

		// Past: arrived, cancelled or completed; under way is upcoming however late it is.
		db.execute("UPDATE ride.rides SET departure_at = now() - interval '2 days', booking_cutoff_at = now() - interval '2 days', "
				+ "arrival_at = now() - interval '47 hours' WHERE id = ?::uuid", ids.get(0));
		db.execute("UPDATE ride.rides SET departure_at = now() - interval '1 days', booking_cutoff_at = now() - interval '1 days', "
				+ "arrival_at = now() - interval '23 hours', status = 'COMPLETED' WHERE id = ?::uuid", ids.get(1));
		db.execute("UPDATE ride.rides SET departure_at = now() - interval '3 days', booking_cutoff_at = now() - interval '3 days', "
				+ "arrival_at = now() - interval '71 hours', status = 'IN_PROGRESS' WHERE id = ?::uuid", ids.get(2));
		cancel(driver, UUID.fromString(ids.get(3))).andExpect(status().isOk());
		assertThat(listed("past", 2)).isEqualTo(List.of(ids.get(3), ids.get(1), ids.get(0)));
		assertThat(listed("upcoming", 1)).isEqualTo(List.of(ids.get(2), ids.get(4)));
		refused(fixtures.as(driver, get("/v1/driver/rides?scope=all"), ""), 400, "VALIDATION_FAILED");
		refused(fixtures.as(driver, get("/v1/driver/rides?cursor=nonsense"), ""), 400, "VALIDATION_FAILED");
	}

	private List<String> listed(String scope, int pageSize) throws Exception {
		List<String> ids = new ArrayList<>();
		String cursor = "";
		while (cursor != null) {
			String page = body(fixtures.as(driver, get("/v1/driver/rides?scope=" + scope + "&limit=" + pageSize + "&cursor=" + cursor), "")
				.andExpect(status().isOk()));
			ids.addAll(JsonPath.<List<String>>read(page, "$.items[*].id"));
			cursor = page.contains("nextCursor") ? JsonPath.read(page, "$.nextCursor") : null;
		}
		return ids;
	}

	@Test
	void anotherDriversRideDoesNotExist() throws Exception {
		UUID id = published(ride(driver, route, morning(2), 3));
		Driver other = fixtures.driver();
		refused(fixtures.as(other, get("/v1/driver/rides/" + id), ""), 404, "NOT_FOUND");
		refused(cancel(other, id), 404, "NOT_FOUND");
		fixtures.as(other, get("/v1/driver/rides"), "").andExpect(jsonPath("$.items.length()").value(0));
		fixtures.as(driver, get("/v1/driver/rides/" + id), "").andExpect(jsonPath("$.status").value("PUBLISHED"));
		refused(fixtures.as(driver, get("/v1/driver/rides/" + UUID.randomUUID()), ""), 404, "NOT_FOUND");
	}

	// ------------------------------------------------------------------------------------------------ cancel

	@Test
	void aRideCanBeCancelledOnceAndOnlyBeforeItStarts() throws Exception {
		UUID id = published(ride(driver, route, morning(2), 3));
		refused(fixtures.as(driver, post("/v1/driver/rides/" + id + "/cancel"), "{\"reason\":\"  \"}"), 400,
				"VALIDATION_FAILED");
		cancel(driver, id).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELLED"))
			.andExpect(jsonPath("$.cancelReason").value("The car broke down"));
		refused(cancel(driver, id), 409, "INVALID_STATE");
		assertThat(history(id)).containsExactly("null>PUBLISHED DRIVER", "PUBLISHED>CANCELLED DRIVER");
		await(() -> events.cancelled(id).size() == 1);
		assertThat(events.cancelled(id).getFirst().reasonCode()).isEqualTo("DRIVER_CANCELLED");

		UUID started = published(ride(driver, route, morning(3), 3));
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS' WHERE id = ?", started);
		refused(cancel(driver, started), 409, "INVALID_STATE");
	}

	@Test
	void suspendingADriverCancelsTheirOpenRides() throws Exception {
		UUID open = published(ride(driver, route, morning(2), 3));
		UUID started = published(ride(driver, route, morning(3), 3));
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS' WHERE id = ?", started);
		Driver other = fixtures.driver();
		UUID unaffected = UUID.fromString(JsonPath.read(
				body(fixtures.as(other, post("/v1/driver/rides"), ride(other, route, morning(2), 3))), "$.id"));

		mvc.perform(post("/admin/v1/drivers/" + driver.id() + "/suspend")
			.header(HttpHeaders.AUTHORIZATION, new StaffTokens(db, tokens).staffToken("VERIFICATION_OFFICER"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"Safety report\"}")).andExpect(status().isOk());

		await(() -> "CANCELLED".equals(storedStatus(open)));
		fixtures.as(driver, get("/v1/driver/rides/" + open), "")
			.andExpect(jsonPath("$.cancelReason").value("DRIVER_SUSPENDED"));
		assertThat(history(open)).containsExactly("null>PUBLISHED DRIVER", "PUBLISHED>CANCELLED SYSTEM");
		await(() -> events.cancelled(open).size() == 1);
		assertThat(storedStatus(started)).isEqualTo("IN_PROGRESS");
		assertThat(storedStatus(unaffected)).isEqualTo("PUBLISHED");
	}

	/** Delivery is at least once and can be late: rides published after a reinstatement stay. */
	@Test
	void aLateOrRepeatedSuspensionEventIsHarmless() throws Exception {
		UUID before = published(ride(driver, route, morning(2), 3));
		DriverStatusChanged event = new DriverStatusChanged(UUID.randomUUID(), driver.id(), DriverStatus.APPROVED,
				DriverStatus.DEACTIVATED, Instant.now());
		UUID after = published(ride(driver, route, morning(3), 3));
		tx.executeWithoutResult(status -> publisher.publishEvent(event));
		await(() -> "CANCELLED".equals(storedStatus(before)));
		assertThat(storedStatus(after)).isEqualTo("PUBLISHED");
		tx.executeWithoutResult(status -> publisher.publishEvent(event));
		Thread.sleep(500);
		assertThat(history(before)).hasSize(2);
		assertThat(events.cancelled(before)).hasSize(1);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private UUID published(String json) throws Exception {
		return UUID.fromString(JsonPath
			.read(body(fixtures.as(driver, post("/v1/driver/rides"), json).andExpect(status().isCreated())), "$.id"));
	}

	private int statusOf(Driver caller, String json) throws Exception {
		return fixtures.as(caller, post("/v1/driver/rides"), json).andReturn().getResponse().getStatus();
	}

	private ResultActions notPublished(String json, int httpStatus, String code) throws Exception {
		return notPublished(driver, json, httpStatus, code);
	}

	private ResultActions notPublished(Driver caller, String json, int httpStatus, String code) throws Exception {
		return refused(fixtures.as(caller, post("/v1/driver/rides"), json), httpStatus, code);
	}

	private void notEligible(String json, String detail) throws Exception {
		notPublished(json, 403, "DRIVER_NOT_ELIGIBLE")
			.andExpect(jsonPath("$.detail").value(Matchers.containsString(detail)));
	}

	private void badLocations(String member, String detail) throws Exception {
		notPublished(with(ride(driver, route, morning(2), 3), member), 422, "COLLECTION_LOCATION_INVALID")
			.andExpect(jsonPath("$.detail").value(Matchers.containsString(detail)));
	}

	private void badPolicy(String json) throws Exception {
		notPublished(json, 422, "INVALID_DEPARTURE_POLICY");
	}

	private ResultActions cancel(Driver caller, UUID id) throws Exception {
		return fixtures.as(caller, post("/v1/driver/rides/" + id + "/cancel"), "{\"reason\":\" The car broke down \"}");
	}

	private static ResultActions refused(ResultActions result, int httpStatus, String code) throws Exception {
		return result.andExpect(status().is(httpStatus))
			.andExpect(jsonPath("$.code").value(code))
			.andExpect(jsonPath("$.detail").isNotEmpty());
	}

	private List<String> history(UUID rideId) {
		return db.resultQuery("SELECT coalesce(from_status, 'null') || '>' || to_status || ' ' || actor_type "
				+ "FROM ride.ride_status_history WHERE ride_id = ? ORDER BY at, id", rideId).fetch(0, String.class);
	}

	private String storedStatus(UUID rideId) {
		return db.resultQuery("SELECT status FROM ride.rides WHERE id = ?", rideId).fetchOne(0, String.class);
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
