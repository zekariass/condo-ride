package com.condoride.api.demand.application;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.TestNumbers;
import com.condoride.api.admin.application.Rules;
import com.condoride.api.booking.application.CancellationTerms;
import com.condoride.api.booking.application.JoinableRides;
import com.condoride.api.booking.application.RepeatableRides;
import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.demand.QueryCount;
import com.condoride.api.demand.infrastructure.SearchStore;
import com.condoride.api.demand.infrastructure.SearchStore.SearchPath;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.payment.application.PaymentRounds;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.ride.application.Punctuality;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import com.condoride.api.ride.application.RideSearch;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.safety.application.Ratings;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.ride.application.RideFixtures.addis;
import static com.condoride.api.ride.application.RideFixtures.body;
import static com.condoride.api.ride.application.RideFixtures.location;
import static com.condoride.api.ride.application.RideFixtures.locations;
import static com.condoride.api.ride.application.RideFixtures.morning;
import static com.condoride.api.ride.application.RideFixtures.ride;
import static com.condoride.api.ride.application.RideFixtures.today;
import static com.condoride.api.ride.application.RideFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Searching rides, ride details, stops and the route timeline (API specification §2.2, §2.3, §3.2). */
@IntegrationTest
class RideDiscoveryTests {

	/** One metre of latitude, in degrees. */
	private static final double METRE = 1 / 111_195.0;

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	QueryCount queries;

	@Autowired
	Rides rides;

	@Autowired
	RideSearch rideSearch;

	@Autowired
	JoinableRides joinableRides;

	@Autowired
	Punctuality punctuality;

	@Autowired
	Ratings ratings;

	@Autowired
	OfferedSections sections;

	@Autowired
	WalkableStops walkableStops;

	@Autowired
	PublishEligibility eligibility;

	@Autowired
	Vehicles vehicles;

	@Autowired
	RouteCatalog routes;

	@Autowired
	PlaceCatalog places;

	@Autowired
	Fares fares;

	@Autowired
	SearchStore searches;

	@Autowired
	RateLimiter rateLimiter;

	@Autowired
	CancellationTerms cancellation;

	@Autowired
	RepeatableRides repeats;

	@Autowired
	DemandProperties properties;

	@Autowired
	JsonMapper json;

	@Autowired
	java.time.Clock clock;

	@Autowired
	Rules rules;

	private RideFixtures fixtures;

	private Driver driver;

	private Route route;

	private UUID passenger;

	private String bearer;

	private double lat;

	private double lng;

	@BeforeEach
	void setUp() {
		fixtures = new RideFixtures(mvc, db, tokens);
		driver = fixtures.driver();
		passenger = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)", passenger,
				"+2517" + TestNumbers.next());
		bearer = "Bearer " + tokens.issueForUser(passenger, List.of("PASSENGER")).value();
		// The shared fixtures put every route in the same streets; searching by distance needs a place of its own.
		lat = ThreadLocalRandom.current().nextDouble(1, 14);
		lng = ThreadLocalRandom.current().nextDouble(20, 60);
		route = apart(fixtures.route());
	}

	/** Moves the stops to this test's own area, about 2 km apart from west to east. */
	private Route apart(Route moved) {
		for (int i = 0; i < moved.places().size(); i++) {
			db.execute("UPDATE geo.places SET location = ST_MakePoint(?, ?)::geography WHERE id = ?", lng + i * 0.02, lat,
					moved.places().get(i));
		}
		return moved;
	}

	// ------------------------------------------------------------------------------------------------ results

	@Test
	void aResultShowsTheSectionAndNothingPrivateAboutTheDriver() throws Exception {
		Instant departure = morning(1);
		UUID id = published(driver, departure, 3);
		String plate = db.fetchValue("SELECT plate_number FROM fleet.vehicles WHERE id = ?", driver.vehicle()).toString();

		String result = body(search(between(1, 3, 2)).andExpect(status().isOk())
			.andExpect(jsonPath("$.searchId").exists())
			.andExpect(jsonPath("$.emptyState").doesNotExist())
			.andExpect(jsonPath("$.nextCursor").doesNotExist())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].candidateType").value("PUBLISHED_RIDE"))
			.andExpect(jsonPath("$.items[0].rideId").value(id.toString()))
			.andExpect(jsonPath("$.items[0].route.id").value(route.id().toString()))
			.andExpect(jsonPath("$.items[0].route.directionType").value("OUTBOUND"))
			.andExpect(jsonPath("$.items[0].pickup.seq").value(1))
			.andExpect(jsonPath("$.items[0].pickup.nameAm").value("ፌርማታ 1"))
			.andExpect(jsonPath("$.items[0].pickup.walkMeters").value(0))
			.andExpect(jsonPath("$.items[0].pickup.at").value(departure.plusSeconds(600).toString()))
			.andExpect(jsonPath("$.items[0].dropoff.seq").value(3))
			.andExpect(jsonPath("$.items[0].dropoff.at").value(departure.plusSeconds(1800).toString()))
			.andExpect(jsonPath("$.items[0].vehicle.model").value("Corolla"))
			.andExpect(jsonPath("$.items[0].vehicle.plateMasked").value("3-AA••••" + plate.substring(plate.length() - 1)))
			.andExpect(jsonPath("$.items[0].driver.firstName").value("Abel"))
			.andExpect(jsonPath("$.items[0].driver.photoId").value(RideFixtures.photoOf(db, driver.id())))
			.andExpect(jsonPath("$.items[0].driver.verified").value(true))
			.andExpect(jsonPath("$.items[0].driver.rating").doesNotExist())
			.andExpect(jsonPath("$.items[0].seatsAvailable").value(3))
			.andExpect(jsonPath("$.items[0].paymentMethods[0]").value("CASH"))
			.andExpect(jsonPath("$.items[0].departureCommitment").value("GUARANTEED"))
			.andExpect(jsonPath("$.items[0].conditionalDeparture").doesNotExist())
			.andExpect(jsonPath("$.items[0].reasons[0]").value("PICKUP_IN_WINDOW")));

		int perSeat = JsonPath.read(result, "$.items[0].farePerSeat.amountMinor");
		int total = JsonPath.read(result, "$.items[0].total.amountMinor");
		assertThat(perSeat).isPositive();
		assertThat(total).isEqualTo(2 * perSeat);
		assertThat(result).doesNotContain(driver.id().toString(), driver.vehicle().toString(), "Tesfaye", plate, "+251");

		String details = body(details(id, "").andExpect(status().isOk()));
		assertThat(details).doesNotContain(driver.id().toString(), driver.vehicle().toString(), "Tesfaye", plate, "+251");
	}

	@Test
	void theOppositeDirectionIsNeverFound() throws Exception {
		published(driver, morning(1), 3);
		search(between(3, 1, 1)).andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.emptyState.code").value("NO_MATCH"))
			.andExpect(jsonPath("$.emptyState.actions", org.hamcrest.Matchers.contains("CREATE_ROUTE_ALERT", "WIDEN_WINDOW", "INCREASE_WALK")));
		// An alert cannot be made from a point.
		search(criteria(place(route.places().get(3)), "{\"point\":{\"lat\":%s,\"lng\":%s}}".formatted(lat, lng), null, 1))
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.emptyState.actions", org.hamcrest.Matchers.contains("WIDEN_WINDOW", "INCREASE_WALK")));
	}

	/** Two stops lie between the two ends, near both. Going back, their order alone would look like a match. */
	@Test
	void stopsNearBothEndsDoNotLetTheOppositeDirectionIn() throws Exception {
		place(0, 0);
		place(1, 400);
		place(2, 800);
		place(3, 1200);
		place(4, 50_000);
		published(driver, morning(1), 3);
		// From stop 3 back to stop 0: stops 1 and 2 are both within 1000 m of walking from either end.
		String back = criteria(place(route.places().get(3)), place(route.places().get(0)), "\"maxWalkMeters\":1200", 1);
		ids(search(back), 0);
		String forth = criteria(place(route.places().get(0)), place(route.places().get(3)), "\"maxWalkMeters\":1200", 1);
		assertThat(ids(search(forth), 1)).hasSize(1);
	}

	@Test
	void seatsCountOnTheRequestedSectionOnly() throws Exception {
		UUID id = published(driver, morning(1), 3);
		tx.executeWithoutResult(status -> rides.reserve(id, 0, 2, 3));

		ids(search(between(0, 4, 1)), 0);
		ids(search(between(1, 3, 1)), 0);
		search(between(2, 4, 3)).andExpect(jsonPath("$.items[0].seatsAvailable").value(3));
		ids(search(between(2, 4, 4)), 0);
	}

	@Test
	void onlyThePickupsAndDropoffsOfTheRideItselfCount() throws Exception {
		List<UUID> stops = route.places();
		publish(driver, with(ride(driver, route, morning(1), 3), locations(location(stops.get(0), true, false, true),
				location(stops.get(2), false, true, false), location(stops.get(4), false, true, false))));
		ids(search(between(0, 2, 1)), 1);
		ids(search(between(0, 3, 1)), 0);
		ids(search(between(2, 4, 1)), 0);
	}

	@Test
	void aPointFindsTheBestOfTheStopsWithinWalkingDistance() throws Exception {
		// Stops 0 and 1 are 200 m and 100 m from the point; stop 2 is too far away.
		place(0, -200);
		place(1, 100);
		place(2, 900);
		UUID id = published(driver, morning(1), 3);
		String result = body(search(criteria("{\"point\":{\"lat\":%s,\"lng\":%s}}".formatted(lat, lng),
				place(route.places().get(4)), "\"maxWalkMeters\":500", 1))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].rideId").value(id.toString()))
			.andExpect(jsonPath("$.items[0].pickup.seq").value(1)));
		int walk = JsonPath.read(result, "$.items[0].pickup.walkMeters");
		assertThat(walk).isBetween(128, 132);
		assertThat(JsonPath.<List<String>>read(result, "$.items[0].reasons")).contains("WALK_" + walk + "M");

		// 100 m in a straight line is more than 120 m of walking.
		ids(search(criteria("{\"point\":{\"lat\":%s,\"lng\":%s}}".formatted(lat, lng), place(route.places().get(4)),
				"\"maxWalkMeters\":120", 1)), 0);
	}

	// ------------------------------------------------------------------------------------------------ bookable

	@Test
	void ridesThatCannotBeBookedAreLeftOut() throws Exception {
		Driver other = fixtures.driver();
		UUID good = published(other, morning(3), 3);
		published(driver, morning(3), 3);
		String wanted = window(morning(3).minusSeconds(3600), morning(3).plusSeconds(7200), "LEAVE_AFTER");
		String search = criteria(place(route.places().get(0)), place(route.places().get(4)), wanted, 1);
		ids(search(search), 2);

		// The day of departure counts, not today.
		fixtures.setExpiry(driver.id(), "THIRD_PARTY_INSURANCE", today().plusDays(2));
		assertThat(ids(search(search), 1)).containsExactly(good.toString());
		fixtures.setExpiry(driver.id(), "THIRD_PARTY_INSURANCE", today().plusDays(3));
		ids(search(search), 2);
		db.execute("UPDATE driver.driver_profiles SET verification_status = 'SUSPENDED', suspension_reason = 'x' WHERE user_id = ?",
				driver.id());
		assertThat(ids(search(search), 1)).containsExactly(good.toString());

		// Drivers do not find their own rides.
		body(searchAs(other.bearer(), search).andExpect(jsonPath("$.items.length()").value(0)));

		db.execute("UPDATE ride.rides SET booking_cutoff_at = now() - interval '1 minute' WHERE id = ?", good);
		ids(search(search), 0);
		db.execute("UPDATE ride.rides SET booking_cutoff_at = departure_at WHERE id = ?", good);
		ids(search(search), 1);
		db.execute("UPDATE geo.routes SET status = 'PAUSED' WHERE id = ?", route.id());
		ids(search(search), 0);
	}

	@Test
	void aRideWithoutAFareIsLeftOutAndTheOthersStay() throws Exception {
		UUID good = published(driver, morning(1), 3);
		UUID unpriced = published(fixtures.driver(), morning(1), 3);
		db.execute("INSERT INTO fleet.vehicle_categories (code, name_en, name_am, default_max_seats, active) "
				+ "VALUES ('UNPRICED', 'U', 'ዩ', 4, false) ON CONFLICT DO NOTHING");
		db.execute("UPDATE ride.rides SET vehicle_category_code = 'UNPRICED' WHERE id = ?", unpriced);
		assertThat(ids(search(between(0, 4, 1)), 1)).containsExactly(good.toString());
		timeline("").andExpect(jsonPath("$.length()").value(1));
	}

	@Test
	void categoryFareAndPaymentNarrowTheResults() throws Exception {
		published(driver, morning(1), 3);
		String result = body(search(between(0, 4, 1)));
		int fare = JsonPath.read(result, "$.items[0].farePerSeat.amountMinor");
		ids(search(between(0, 4, 1, "\"vehicleCategory\":\"MINIVAN\"")), 0);
		ids(search(between(0, 4, 1, "\"vehicleCategory\":\"CAR\"")), 1);
		String fareLimit = "\"maxFarePerSeat\":{\"amountMinor\":%d,\"currency\":\"ETB\"}";
		ids(search(between(0, 4, 1, fareLimit.formatted(fare))), 1);
		ids(search(between(0, 4, 1, fareLimit.formatted(fare - 1))), 0);
		db.execute("UPDATE ride.rides SET cash_allowed = false WHERE driver_id = ?", driver.id());
		ids(search(between(0, 4, 1, "\"paymentPreference\":\"ANY\"")), 0);
		online(() -> {
			ids(search(between(0, 4, 1, "\"paymentPreference\":\"CASH\"")), 0);
			ids(search(between(0, 4, 1, "\"paymentPreference\":\"ANY\"")), 1);
			return null;
		});
	}

	// ------------------------------------------------------------------------------------------------ time and tabs

	@Test
	void withoutAWindowTheSearchEndsWithTomorrowInAddisAbaba() throws Exception {
		UUID late = published(driver, addis(today().plusDays(1), "23:59"), 3);
		published(fixtures.driver(), addis(today().plusDays(2), "00:00"), 3);
		assertThat(ids(search(between(0, 4, 1)), 1)).containsExactly(late.toString());
	}

	@Test
	void theWindowIsAboutThePickupOrForArriveByTheDropoff() throws Exception {
		Instant departure = morning(2);
		published(driver, departure, 3);
		Instant pickup = departure.plusSeconds(600);
		Instant dropoff = departure.plusSeconds(1800);
		ids(search(between(1, 3, 1, window(pickup, pickup.plusSeconds(60), "LEAVE_AFTER"))), 1);
		ids(search(between(1, 3, 1, window(pickup.plusSeconds(1), pickup.plusSeconds(60), "LEAVE_AFTER"))), 0);
		ids(search(between(1, 3, 1, window(pickup.minusSeconds(60), pickup.plusSeconds(60), "AROUND"))), 1);
		ids(search(between(1, 3, 1, window(dropoff.minusSeconds(60), dropoff, "ARRIVE_BY"))), 1);
		ids(search(between(1, 3, 1, window(dropoff.minusSeconds(60), dropoff.minusSeconds(1), "ARRIVE_BY"))), 0);
		ids(search(between(1, 3, 1, window(pickup, pickup.plusSeconds(60), "ARRIVE_BY"))), 0);
	}

	@Test
	void tabsAreViewsOfTheSameResults() throws Exception {
		UUID soon = published(driver, Instant.now().plus(Duration.ofMinutes(20)).truncatedTo(ChronoUnit.SECONDS), 3);
		UUID later = published(fixtures.driver(), Instant.now().plus(Duration.ofMinutes(45)).truncatedTo(ChronoUnit.SECONDS), 3);
		db.execute("UPDATE ride.rides SET published_at = now() - interval '13 hours' WHERE id = ?", later);

		assertThat(ids(search(between(0, 4, 1)), 2)).containsExactly(soon.toString(), later.toString());
		assertThat(ids(tab("DEPARTING_SOON"), 1)).containsExactly(soon.toString());
		assertThat(ids(tab("SCHEDULED"), 1)).containsExactly(later.toString());
		assertThat(ids(tab("NEW"), 1)).containsExactly(soon.toString());
		ids(tab("AVAILABLE_SEATS"), 2);
		tab("ON_THE_WAY").andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(0))
			.andExpect(jsonPath("$.emptyState.actions", org.hamcrest.Matchers.contains("CREATE_ROUTE_ALERT", "INCREASE_WALK")));
		search(between(0, 4, 1))
			.andExpect(jsonPath("$.items[0].tabs", org.hamcrest.Matchers.contains("NEW", "DEPARTING_SOON", "AVAILABLE_SEATS")))
			.andExpect(jsonPath("$.items[1].tabs", org.hamcrest.Matchers.contains("SCHEDULED", "AVAILABLE_SEATS")));
	}

	// ------------------------------------------------------------------------------------------------ paging and log

	@Test
	void pagesNeitherRepeatNorSkipWhileRidesChange() throws Exception {
		List<String> published = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			published.add(published(fixtures.driver(), morning(1).plusSeconds(i * 300), 3).toString());
		}
		String criteria = between(0, 4, 1);
		String first = body(page(criteria, 2, null));
		List<String> seen = new ArrayList<>(itemIds(first));
		assertThat(seen).hasSize(2);

		// A new ride appears, one that was shown fills up, and one of the later ones is cancelled.
		published(fixtures.driver(), morning(1).minusSeconds(300), 3);
		tx.executeWithoutResult(status -> rides.reserve(UUID.fromString(seen.getFirst()), 0, 4, 3));
		String gone = published.stream().filter(id -> !seen.contains(id)).findFirst().orElseThrow();
		db.execute("UPDATE ride.rides SET status = 'CANCELLED', cancelled_at = now(), cancel_reason = 'x' WHERE id = ?::uuid",
				gone);

		String cursor = JsonPath.read(first, "$.nextCursor");
		String second = body(page(criteria, 2, cursor));
		assertThat(JsonPath.<String>read(second, "$.searchId")).isEqualTo(JsonPath.read(first, "$.searchId"));
		assertThat(itemIds(body(page(criteria, 2, cursor)))).isEqualTo(itemIds(second));
		seen.addAll(itemIds(second));
		String third = body(page(criteria, 2, JsonPath.read(second, "$.nextCursor")).andExpect(
				jsonPath("$.nextCursor").doesNotExist()));
		seen.addAll(itemIds(third));

		published.remove(gone);
		assertThat(seen).containsExactlyInAnyOrderElementsOf(published);
		assertThat(db.fetchCount(org.jooq.impl.DSL.table("demand.match_searches"),
				org.jooq.impl.DSL.condition("passenger_user_id = ?", passenger))).isEqualTo(1);

		page(between(0, 3, 1), 2, cursor).andExpect(status().isBadRequest());
		page(criteria, 2, "bm9wZQ").andExpect(status().isBadRequest());
		mvc.perform(post("/v1/rides/search").header(HttpHeaders.AUTHORIZATION, driver.bearer())
			.contentType(MediaType.APPLICATION_JSON)
			.content(with(with("{\"criteria\":" + criteria + "}", "\"limit\":2"), "\"cursor\":\"" + cursor + "\"")))
			.andExpect(status().isBadRequest());
	}

	@Test
	void theStoredSearchKeepsNoExactPointAndIsPurgedAfterNinetyDays() throws Exception {
		String result = body(search(criteria("{\"point\":{\"lat\":9.0123456,\"lng\":38.7654321}}",
				place(route.places().get(4)), null, 1)).andExpect(status().isOk()));
		UUID searchId = UUID.fromString(JsonPath.read(result, "$.searchId"));
		String stored = db.fetchValue("SELECT criteria::text FROM demand.match_searches WHERE id = ?", searchId).toString();
		assertThat(stored).contains("9.012", "38.765").doesNotContain("9.0123", "38.7654");

		SearchPurgeJob job = new SearchPurgeJob(searches, properties, clock);
		db.execute("UPDATE demand.match_searches SET created_at = now() - interval '89 days' WHERE id = ?", searchId);
		job.execute(null);
		assertThat(searches.find(searchId, passenger, SearchPath.BROWSE)).isPresent();
		db.execute("UPDATE demand.match_searches SET created_at = now() - interval '91 days' WHERE id = ?", searchId);
		job.execute(null);
		assertThat(searches.find(searchId, passenger, SearchPath.BROWSE)).isEmpty();
	}

	@Test
	void theNumberOfQueriesDoesNotGrowWithTheResults() throws Exception {
		published(driver, morning(1), 3);
		int one = queries.of(() -> ids(search(between(0, 4, 1)), 1));
		int oneDeparture = queries.of(() -> timeline("").andExpect(jsonPath("$.length()").value(1)));
		for (int i = 1; i <= 9; i++) {
			// Other drivers, other days and times: nothing can be shared by accident.
			published(fixtures.driver(), morning(1).plusSeconds(i * 420), 3);
		}
		int ten = queries.of(() -> ids(search(between(0, 4, 1)), 10));
		int tenDepartures = queries.of(() -> timeline("").andExpect(jsonPath("$.length()").value(10)));
		assertThat(ten).isEqualTo(one).isLessThanOrEqualTo(36);
		assertThat(tenDepartures).isEqualTo(oneDeparture).isLessThanOrEqualTo(24);
	}

	@Test
	void theNumberOfQueriesDoesNotGrowWithRidesOnTheirWay() throws Exception {
		underWay(driver);
		int one = queries.of(() -> ids(search(between(1, 4, 1)), 1));
		int oneDeparture = queries.of(() -> timeline("").andExpect(jsonPath("$.length()").value(1)));
		for (int i = 0; i < 5; i++) {
			underWay(fixtures.driver());
		}
		int six = queries.of(() -> ids(search(between(1, 4, 1)), 6));
		int sixDepartures = queries.of(() -> timeline("").andExpect(jsonPath("$.length()").value(6)));
		assertThat(six).isEqualTo(one).isLessThanOrEqualTo(60);
		assertThat(sixDepartures).isEqualTo(oneDeparture).isLessThanOrEqualTo(55);
	}

	/** Started 5 minutes ago, 10 minutes away from stop 1, as the ride module stores it. */
	private void underWay(Driver by) throws Exception {
		UUID id = published(by, Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS), 3);
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = now() - interval '5 minutes', "
				+ "departure_at = departure_at - interval '65 minutes', arrival_at = arrival_at - interval '65 minutes', "
				+ "booking_cutoff_at = booking_cutoff_at - interval '65 minutes' WHERE id = ?", id);
		db.execute("UPDATE ride.ride_stops SET planned_arrival_at = planned_arrival_at - interval '65 minutes', "
				+ "planned_departure_at = planned_departure_at - interval '65 minutes', "
				+ "departed_at = CASE WHEN seq = 0 THEN now() END WHERE ride_id = ?", id);
		db.execute("INSERT INTO ride.ride_positions (ride_id, recorded_at, location, offset_m, offset_at, legs_from, "
				+ "legs_stop_seqs, legs_drive_s, legs_approximate) VALUES (?, now(), ST_MakePoint(38.7, 9.01)::geography, 10, "
				+ "now(), now(), '{1,2,3,4}', '{600,1200,1800,2400}', false)", id);
	}

	// ------------------------------------------------------------------------------------------------ refusals

	@Test
	void impossibleCriteriaAreRefused() throws Exception {
		String from = place(route.places().get(0));
		String to = place(route.places().get(4));
		Instant now = Instant.now();
		refused(criteria("{}", to, null, 1), "criteria.origin");
		refused(criteria("{\"placeId\":\"%s\",\"point\":{\"lat\":9,\"lng\":38}}".formatted(route.places().get(0)), to, null, 1),
				"criteria.origin");
		refused(criteria("{\"point\":{\"lat\":91,\"lng\":38}}", to, null, 1), "criteria.origin.point.lat");
		refused(criteria(place(UUID.randomUUID()), to, null, 1), "criteria.origin.placeId");
		refused(criteria(from, from, null, 1), "criteria.destination");
		refused(criteria(from, to, null, 0), "criteria.seats");
		refused(criteria(from, to, "\"maxWalkMeters\":2001", 1), "criteria.maxWalkMeters");
		refused(criteria(from, to, "\"maxFarePerSeat\":{\"amountMinor\":-1,\"currency\":\"ETB\"}", 1),
				"criteria.maxFarePerSeat");
		refused(criteria(from, to, window(now.plusSeconds(60), now, "AROUND"), 1), "criteria.window.end");
		refused(criteria(from, to, window(now.minusSeconds(60), now.minusSeconds(30), "AROUND"), 1), "criteria.window.end");
		refused(criteria(from, to, window(now, now.plus(Duration.ofDays(8)), "AROUND"), 1), "criteria.window.end");
		refused(criteria(from, to, window(now.plus(Duration.ofDays(31)), now.plus(Duration.ofDays(32)), "AROUND"), 1),
				"criteria.window.start");
		page(criteria(from, to, null, 1), 51, null).andExpect(status().isBadRequest());
		mvc.perform(post("/v1/rides/search").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void searchesAreLimitedPerUser() throws Exception {
		String criteria = between(0, 4, 1);
		for (int i = 0; i < properties.searchesPerUser().max(); i++) {
			search(criteria).andExpect(status().isOk());
		}
		search(criteria).andExpect(status().isTooManyRequests()).andExpect(jsonPath("$.code").value("RATE_LIMITED"));
		searchAs(driver.bearer(), criteria).andExpect(status().isOk());
	}

	// ------------------------------------------------------------------------------------------------ details

	@Test
	void detailsDefaultToTheWholeRideAndFollowTheChosenSection() throws Exception {
		Instant departure = morning(1);
		UUID id = published(driver, departure, 3);
		tx.executeWithoutResult(status -> rides.reserve(id, 0, 1, 2));
		details(id, "").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PUBLISHED"))
			.andExpect(jsonPath("$.bookable").value(true))
			.andExpect(jsonPath("$.notBookableReason").doesNotExist())
			.andExpect(jsonPath("$.pickup.seq").value(0))
			.andExpect(jsonPath("$.pickup.walkMeters").doesNotExist())
			.andExpect(jsonPath("$.dropoff.seq").value(4))
			.andExpect(jsonPath("$.seatsAvailable").value(1))
			.andExpect(jsonPath("$.bookingCutoffAt").value(departure.minusSeconds(600).toString()))
			.andExpect(jsonPath("$.geometry.type").value("LineString"))
			.andExpect(jsonPath("$.cancellationPolicy.freeUntilMinutes").value(60))
			.andExpect(jsonPath("$.cancellationPolicy.cashFree").value(true))
			.andExpect(jsonPath("$.stops.length()").value(5))
			.andExpect(jsonPath("$.stops[0].seatsFreeFromHere").value(1))
			.andExpect(jsonPath("$.stops[1].seatsFreeFromHere").value(3))
			.andExpect(jsonPath("$.stops[4].seatsFreeFromHere").doesNotExist())
			.andExpect(jsonPath("$.stops[4].pickup").value(false));

		String section = body(details(id, "?pickupPlaceId=" + route.places().get(1) + "&dropoffPlaceId=" + route.places().get(3)
				+ "&seats=3").andExpect(jsonPath("$.bookable").value(true)).andExpect(jsonPath("$.seatsAvailable").value(3)));
		String found = body(search(between(1, 3, 3)));
		assertThat(JsonPath.<Integer>read(section, "$.total.amountMinor"))
			.isEqualTo(JsonPath.<Integer>read(found, "$.items[0].total.amountMinor"));

		details(id, "?pickupPlaceId=" + route.places().get(4)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("pickupPlaceId"));
		details(id, "?pickupPlaceId=" + route.places().get(3) + "&dropoffPlaceId=" + route.places().get(1))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("dropoffPlaceId"));
	}

	@Test
	void detailsSayWhyARideCannotBeBooked() throws Exception {
		UUID id = published(driver, morning(2), 3);
		reason(id, bearer, "?seats=4", "FULL");
		reason(id, driver.bearer(), "", "OWN_RIDE");
		db.execute("UPDATE ride.rides SET booking_cutoff_at = now() - interval '1 minute' WHERE id = ?", id);
		reason(id, bearer, "", "CUTOFF_PASSED");
		fixtures.setExpiry(driver.id(), "DRIVING_LICENCE", today().plusDays(1));
		reason(id, bearer, "", "NOT_AVAILABLE");
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS' WHERE id = ?", id);
		reason(id, bearer, "", "NOT_AVAILABLE");
	}

	/** Nobody could pay for such a ride, so it is offered again only when the driver may take cash. */
	@Test
	void ridesOfDriversWhoMayNotTakeCashAreNotOffered() throws Exception {
		UUID good = published(fixtures.driver(), morning(1), 3);
		UUID cashOnly = published(driver, morning(1), 3);
		mayTakeCash(false);
		assertThat(ids(search(between(0, 4, 1)), 1)).containsExactly(good.toString());
		timeline("").andExpect(jsonPath("$.length()").value(1));
		reason(cashOnly, bearer, "", "CASH_NOT_AVAILABLE");
		reason(cashOnly, bearer, "?seats=4", "CASH_NOT_AVAILABLE");
		reason(cashOnly, driver.bearer(), "", "OWN_RIDE");

		// Where passengers can pay online it stays, without cash.
		online(() -> {
			ids(search(between(0, 4, 1)), 2);
			ids(search(between(0, 4, 1, "\"paymentPreference\":\"CASH\"")), 1);
			return null;
		});

		mayTakeCash(true);
		ids(search(between(0, 4, 1)), 2);
		details(cashOnly, "").andExpect(jsonPath("$.bookable").value(true));
	}

	/** Whatever its driver agreed to. */
	@Test
	void ridesAreNotOfferedInCashWhileThePlatformHasItOff() throws Exception {
		UUID id = published(driver, morning(1), 3);
		try {
			new RuleChanges(mvc, db, tokens).change("cash", 1, Map.of("allowed", 0));
			ids(search(between(0, 4, 1)), 0);
			timeline("").andExpect(jsonPath("$.length()").value(0));
			reason(id, bearer, "", "NOT_AVAILABLE");
			online(() -> {
				ids(search(between(0, 4, 1)), 1);
				ids(search(between(0, 4, 1, "\"paymentPreference\":\"CASH\"")), 0);
				details(id, "").andExpect(jsonPath("$.bookable").value(true))
					.andExpect(jsonPath("$.paymentMethods", Matchers.contains("GATEWAY")));
				return null;
			});
		}
		finally {
			RuleChanges.forget(db);
		}
		ids(search(between(0, 4, 1)), 1);
	}

	private void online(Callable<?> check) throws Exception {
		PaymentRounds.online(db, true);
		try {
			check.call();
		}
		finally {
			PaymentRounds.online(db, false);
		}
	}

	private void mayTakeCash(boolean allowed) {
		db.execute("INSERT INTO settlement.driver_cash_positions (driver_id, unsettled_rides_count, outstanding_minor, "
				+ "max_rides_threshold, max_amount_threshold_minor, cash_eligible, restriction_reason) "
				+ "VALUES (?, 10, 1000, 10, 100000, false, 'MAX_RIDES') ON CONFLICT (driver_id) DO UPDATE SET "
				+ "unsettled_rides_count = ?, cash_eligible = ?, restriction_reason = ?", driver.id(), allowed ? 0 : 10,
				allowed, allowed ? null : "MAX_RIDES");
	}

	@Test
	void endedRidesAreOnlyVisibleWithABookingOnThem() throws Exception {
		UUID id = published(driver, morning(1), 3);
		db.execute("UPDATE ride.rides SET status = 'CANCELLED', cancelled_at = now(), cancel_reason = 'x' WHERE id = ?", id);
		details(id, "").andExpect(status().isNotFound());
		mvc.perform(get("/v1/rides/" + id + "/stops").header(HttpHeaders.AUTHORIZATION, bearer))
			.andExpect(status().isNotFound());
		details(UUID.randomUUID(), "").andExpect(status().isNotFound());

		RideReads withBooking = reads(new Bookings(Map.of(), true));
		assertThat(withBooking.stops(passenger, id)).hasSize(5);
		assertThat(withBooking.details(passenger, id, null, null, 1).bookable()).isFalse();
		assertThatThrownBy(() -> reads(new Bookings(Map.of(), false)).stops(passenger, id))
			.isInstanceOf(ApiException.class);
	}

	@Test
	void aConditionalDepartureShowsHowFarItIsFromItsMinimum() throws Exception {
		Instant departure = morning(1);
		UUID id = publish(driver, with(ride(driver, route, departure, 4),
				"\"departureCommitment\":\"CONDITIONAL\",\"minimumPassengers\":3"));
		details(id, "").andExpect(jsonPath("$.conditionalDeparture.minimumPassengers").value(3))
			.andExpect(jsonPath("$.conditionalDeparture.minimumJourneyRevenue").doesNotExist())
			.andExpect(jsonPath("$.conditionalDeparture.decisionDeadlineAt").value(departure.minusSeconds(1800).toString()))
			.andExpect(jsonPath("$.conditionalDeparture.confirmedPassengers").value(0))
			.andExpect(jsonPath("$.conditionalDeparture.committedRevenue.amountMinor").value(0));

		RideBookings two = new Bookings(Map.of(id, new RideBookings.Confirmed(2, 4200)), false);
		var details = reads(two).details(passenger, id, null, null, 1);
		assertThat(details.conditionalDeparture().confirmedPassengers()).isEqualTo(2);
		assertThat(details.conditionalDeparture().committedRevenue().amountMinor()).isEqualTo(4200);
		RideMatcher matcher = new RideMatcher(rideSearch, two, joinableRides, sections, properties, clock);
		RideSearches withBookings = new RideSearches(matcher, punctuality, ratings, sections, walkableStops, places,
				routes, searches, rateLimiter, properties, rules, json, clock);
		var request = json.readValue("{\"criteria\":" + between(0, 4, 1) + "}", SearchCommands.SearchRequest.class);
		assertThat(withBookings.search(passenger, request).items().getFirst().reasons()).contains("FILLS_MINIMUM");
	}

	// ------------------------------------------------------------------------------------------------ timeline

	@Test
	void theTimelineListsWholeDaysInAddisAbaba() throws Exception {
		UUID tomorrow = published(driver, addis(today().plusDays(1), "23:59"), 3);
		UUID next = published(fixtures.driver(), addis(today().plusDays(2), "00:00"), 3);
		UUID full = published(fixtures.driver(), addis(today().plusDays(1), "12:00"), 3);
		tx.executeWithoutResult(status -> rides.reserve(full, 0, 4, 3));

		timeline("").andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].rideId").value(tomorrow.toString()))
			.andExpect(jsonPath("$[0].vehicle.categoryCode").value("CAR"))
			.andExpect(jsonPath("$[0].vehicle.plateMasked").value(org.hamcrest.Matchers.containsString("••••")))
			.andExpect(jsonPath("$[0].driver.firstName").isNotEmpty())
			.andExpect(jsonPath("$[0].driver.photoId").isNotEmpty())
			.andExpect(jsonPath("$[0].driver.rating").doesNotExist())
			.andExpect(jsonPath("$[0].pickup.placeId").value(route.places().getFirst().toString()))
			.andExpect(jsonPath("$[0].dropoff.placeId").value(route.places().getLast().toString()))
			.andExpect(jsonPath("$[0].seatsTotal").value(3))
			.andExpect(jsonPath("$[0].seatsAvailable").value(3))
			.andExpect(jsonPath("$[0].farePerSeat.currency").value("ETB"))
			.andExpect(jsonPath("$[0].onTheWay").value(false))
			.andExpect(jsonPath("$[0].enRoute").doesNotExist())
			.andExpect(jsonPath("$[0].position").doesNotExist());
		timeline("?days=3").andExpect(jsonPath("$[*].rideId",
				org.hamcrest.Matchers.contains(tomorrow.toString(), next.toString())));
		timeline("?days=1&from=" + today().plusDays(2)).andExpect(jsonPath("$[*].rideId",
				org.hamcrest.Matchers.contains(next.toString())));
		timeline("?days=1&from=" + today().minusDays(1)).andExpect(jsonPath("$.length()").value(0));
		timeline("?from=+999999999-12-31").andExpect(status().is(org.hamcrest.Matchers.lessThan(500)));
		timeline("?days=8").andExpect(status().isBadRequest());

		// Free from stop 2 on: still bookable, though not over the whole route.
		tx.executeWithoutResult(status -> rides.release(full, 2, 4, 3));
		timeline("").andExpect(jsonPath("$[*].rideId",
				org.hamcrest.Matchers.contains(full.toString(), tomorrow.toString())))
			.andExpect(jsonPath("$[0].seatsAvailable").value(0));

		db.execute("UPDATE geo.routes SET status = 'PAUSED' WHERE id = ?", route.id());
		timeline("").andExpect(status().isNotFound());
	}

	@Test
	void theTimelineGoesFromTheFirstPickupToTheLastDropoffOfTheRide() throws Exception {
		UUID id = published(driver, morning(1), 3);
		String serves = "UPDATE ride.ride_service_locations SET is_initial_collection = false, pickup_enabled = ?, "
				+ "dropoff_enabled = ? WHERE ride_id = ? AND place_id = ?";
		db.execute(serves, false, true, id, route.places().getFirst());
		db.execute(serves, true, false, id, route.places().getLast());
		String card = body(timeline("").andExpect(jsonPath("$[0].pickup.placeId").value(route.places().get(1).toString()))
			.andExpect(jsonPath("$[0].dropoff.placeId").value(route.places().get(3).toString())));
		// The ride's own screen opens on the same section and fare.
		mvc.perform(get("/v1/rides/" + id).header(HttpHeaders.AUTHORIZATION, bearer))
			.andExpect(jsonPath("$.pickup.at").value(JsonPath.<String>read(card, "$[0].pickup.at")))
			.andExpect(jsonPath("$.farePerSeat.amountMinor")
				.value(JsonPath.<Integer>read(card, "$[0].farePerSeat.amountMinor")));
	}

	@Test
	void theTimelineKeepsRidesOnAnOlderVersionOfTheRoute() throws Exception {
		UUID id = published(driver, morning(1), 3);
		fixtures.version(route.id(), 2, route.places());
		timeline("").andExpect(jsonPath("$[*].rideId", org.hamcrest.Matchers.contains(id.toString())));
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private UUID published(Driver by, Instant departure, int seats) throws Exception {
		return publish(by, ride(by, route, departure, seats));
	}

	private UUID publish(Driver by, String request) throws Exception {
		return UUID.fromString(
				JsonPath.read(body(fixtures.as(by, post("/v1/driver/rides"), request).andExpect(status().isCreated())), "$.id"));
	}

	/** Moves a stop to this many metres north of the test's own point. */
	private void place(int stop, double metresNorth) {
		db.execute("UPDATE geo.places SET location = ST_MakePoint(?, ?)::geography WHERE id = ?", lng,
				lat + metresNorth * METRE, route.places().get(stop));
	}

	private static String place(UUID id) {
		return "{\"placeId\":\"" + id + "\"}";
	}

	private String between(int fromStop, int toStop, int seats) {
		return between(fromStop, toStop, seats, null);
	}

	private String between(int fromStop, int toStop, int seats, String member) {
		return criteria(place(route.places().get(fromStop)), place(route.places().get(toStop)), member, seats);
	}

	private static String criteria(String origin, String destination, String member, int seats) {
		return "{\"origin\":%s,\"destination\":%s,\"seats\":%d%s}".formatted(origin, destination, seats,
				member == null ? "" : "," + member);
	}

	private static String window(Instant start, Instant end, String semantics) {
		return "\"window\":{\"start\":\"%s\",\"end\":\"%s\",\"semantics\":\"%s\"}".formatted(start, end, semantics);
	}

	private ResultActions search(String criteria) throws Exception {
		return searchAs(bearer, criteria);
	}

	private ResultActions searchAs(String who, String criteria) throws Exception {
		return send(who, "{\"criteria\":" + criteria + "}");
	}

	private ResultActions tab(String tab) throws Exception {
		return send(bearer, with("{\"criteria\":" + between(0, 4, 1) + "}", "\"tab\":\"" + tab + "\""));
	}

	private ResultActions page(String criteria, int limit, String cursor) throws Exception {
		String request = with("{\"criteria\":" + criteria + "}", "\"limit\":" + limit);
		return send(bearer, cursor == null ? request : with(request, "\"cursor\":\"" + cursor + "\""));
	}

	private ResultActions send(String who, String request) throws Exception {
		return mvc.perform(post("/v1/rides/search").header(HttpHeaders.AUTHORIZATION, who)
			.contentType(MediaType.APPLICATION_JSON)
			.content(request));
	}

	private void refused(String criteria, String field) throws Exception {
		search(criteria).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value(field));
	}

	private static List<String> ids(ResultActions result, int expected) throws Exception {
		List<String> ids = itemIds(body(result.andExpect(status().isOk())));
		assertThat(ids).hasSize(expected);
		return ids;
	}

	private static List<String> itemIds(String page) {
		return JsonPath.read(page, "$.items[*].rideId");
	}

	private ResultActions details(UUID id, String query) throws Exception {
		return mvc.perform(get("/v1/rides/" + id + query).header(HttpHeaders.AUTHORIZATION, bearer));
	}

	private void reason(UUID id, String who, String query, String reason) throws Exception {
		mvc.perform(get("/v1/rides/" + id + query).header(HttpHeaders.AUTHORIZATION, who))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookable").value(false))
			.andExpect(jsonPath("$.notBookableReason").value(reason));
	}

	private ResultActions timeline(String query) throws Exception {
		return mvc.perform(get("/v1/routes/" + route.id() + "/timeline" + query).header(HttpHeaders.AUTHORIZATION, bearer));
	}

	@Autowired
	com.condoride.api.booking.application.BlockPickups blocks;

	private RideReads reads(RideBookings bookings) {
		return new RideReads(rides, rideSearch, bookings, joinableRides, ratings, sections, eligibility, vehicles, routes,
				places, fares, blocks, cancellation, repeats, clock);
	}

	/** Bookings as the booking module would report them. */
	private record Bookings(Map<UUID, Confirmed> all, boolean any) implements RideBookings {

		@Override
		public Map<UUID, Confirmed> confirmed(Collection<UUID> rideIds) {
			return all;
		}

		@Override
		public boolean hasBooking(UUID rideId, UUID passengerId) {
			return any;
		}

		@Override
		public Map<UUID, Set<UUID>> everBooked(Collection<UUID> passengerIds, Collection<UUID> rideIds) {
			return Map.of();
		}

		@Override
		public Map<UUID, List<Journey>> journeys(Collection<UUID> passengerIds, Instant from, Instant to) {
			return Map.of();
		}

		@Override
		public Map<UUID, List<Journey>> journeysMade(Collection<UUID> passengerIds, Instant from, Instant to) {
			return Map.of();
		}

		@Override
		public List<PastTrip> pastTrips(UUID passengerId, Instant since, int limit) {
			return List.of();
		}

	}

}
