package com.condoride.api.demand.application;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.demand.QueryCount;
import com.condoride.api.demand.application.DemandFixtures.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.demand.application.DemandFixtures.window;
import static com.condoride.api.ride.application.RideFixtures.body;
import static com.condoride.api.ride.application.RideFixtures.morning;
import static com.condoride.api.ride.application.RideFixtures.ride;
import static com.condoride.api.ride.application.RideFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Smart search: the rides of Browse, with what speaks for and against them (API specification §3.3). */
@IntegrationTest
class SmartSearchTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	QueryCount queries;

	private DemandFixtures demand;

	private Passenger hana;

	/** From stop 0 to stop 4 tomorrow, leaving at 07:00 or up to two hours later. */
	private String criteria;

	@BeforeEach
	void setUp() {
		demand = new DemandFixtures(mvc, db, tokens);
		hana = demand.passenger();
		criteria = demand.criteria(0, 4, 1, window(morning(1), morning(1).plusSeconds(7200), "LEAVE_AFTER"));
	}

	@Test
	void theRidesAndTheirOrderAreThoseOfBrowse() throws Exception {
		for (int i = 0; i < 4; i++) {
			demand.published(driver(), morning(1).plusSeconds(i * 900), 3);
		}
		String browse = body(demand.browse(hana, criteria).andExpect(status().isOk()));
		String smart = body(demand.smart(hana, criteria, null).andExpect(status().isOk()));
		assertThat(ids(smart)).hasSize(4).isEqualTo(ids(browse));
		assertThat(scores(smart)).isSortedAccordingTo((a, b) -> Double.compare(b, a)).allMatch(score -> score > 0 && score <= 1);
		assertThat(browse).doesNotContain("\"score\"", "\"tradeOffs\"", "BEST_MATCH");
		assertThat(path(browse)).isEqualTo("BROWSE");
		assertThat(path(smart)).isEqualTo("SMART_SEARCH");
		assertThat(db.fetchValue("SELECT weights_version FROM demand.match_searches WHERE id = ?::uuid", searchId(smart)))
			.isEqualTo(3);
	}

	@Test
	void staffDecideWhatCountsInTheOrder() throws Exception {
		Driver other = driver();
		UUID onTime = demand.publish(other, ride(other, demand.route, morning(1), 3)
			.replace(demand.route.versionId().toString(), longer().toString()));
		UUID cheaper = demand.published(driver(), morning(1).plusSeconds(3000), 3);
		assertThat(ids(body(demand.smart(hana, criteria, null)))).first().isEqualTo(onTime.toString());
		try {
			new RuleChanges(mvc, db, tokens).change("ranking", 3, Map.of("time", 5, "originWalk", 0, "destinationWalk", 0,
					"fare", 100, "reliability", 0, "fill", 0));
			String smart = body(demand.smart(hana, criteria, null));
			assertThat(ids(smart)).first().isEqualTo(cheaper.toString());
			assertThat(db.fetchValue("SELECT weights_version FROM demand.match_searches WHERE id = ?::uuid",
					searchId(smart))).isEqualTo(4);
		}
		finally {
			RuleChanges.forget(db);
		}
	}

	@Test
	void reasonsAndTradeOffsCompareWithTheWishAndTheOtherResults() throws Exception {
		UUID onTime = demand.published(driver(), morning(1), 3);
		UUID later = demand.published(driver(), morning(1).plusSeconds(12 * 60 + 40), 3);
		UUID almost = demand.published(driver(), morning(1).plusSeconds(4 * 60 + 59), 3);
		Driver other = driver();
		UUID dearer = demand.publish(other, ride(other, demand.route, morning(1), 3)
			.replace(demand.route.versionId().toString(), longer().toString()));
		int more = fare(dearer) - fare(onTime);
		assertThat(more).isPositive();

		String result = body(demand.smart(hana, criteria, null));
		assertThat(ids(result)).first().isEqualTo(onTime.toString());
		assertThat(reasons(result, onTime)).containsExactly("BEST_MATCH", "PICKUP_IN_WINDOW", "CHEAPEST");
		assertThat(tradeOffs(result, onTime)).isEmpty();
		assertThat(reasons(result, later)).containsExactly("PICKUP_IN_WINDOW", "CHEAPEST");
		assertThat(tradeOffs(result, later)).containsExactly("LEAVES_12_MIN_LATER");
		assertThat(tradeOffs(result, almost)).isEmpty();
		assertThat(reasons(result, dearer)).containsExactly("PICKUP_IN_WINDOW");
		assertThat(tradeOffs(result, dearer)).containsExactly("COSTS_" + more + "_MORE");
	}

	@Test
	void aWalkIsAReasonOrATradeOffButNeverBoth() throws Exception {
		// Stops 0 and 1 are 100 m and 300 m from where Hana is; a second ride collects only at stop 1.
		demand.move(demand.stop(0), 0, 100);
		demand.move(demand.stop(1), 0, -300);
		UUID near = demand.published(driver(), morning(1), 3);
		Driver other = driver();
		UUID far = demand.publish(other, with(ride(other, demand.route, morning(1), 3),
				RideFixtures.locations(RideFixtures.location(demand.stop(1), true, false, true),
						RideFixtures.location(demand.stop(4), false, true, false))));
		String from = DemandFixtures.criteria(demand.point(0, 0), DemandFixtures.place(demand.stop(4)), 1,
				window(morning(1), morning(1).plusSeconds(7200), "LEAVE_AFTER"));
		String result = body(demand.smart(hana, from, null));
		int walk = JsonPath.<List<Integer>>read(result, "$.items[?(@.rideId == '" + far + "')].pickup.walkMeters").getFirst();
		assertThat(walk).isBetween(380, 395);
		assertThat(reasons(result, near)).anyMatch(code -> code.matches("WALK_1[23]\\dM"));
		assertThat(tradeOffs(result, near)).noneMatch(code -> code.startsWith("WALK_"));
		assertThat(reasons(result, far)).noneMatch(code -> code.startsWith("WALK_"));
		assertThat(tradeOffs(result, far)).containsExactly("LEAVES_10_MIN_LATER", "WALK_" + walk + "M");
		// Browse has no trade-offs, so there it stays a reason.
		assertThat(reasons(body(demand.browse(hana, from)), far)).contains("WALK_" + walk + "M");

		// Alone, the long walk is the shortest there is.
		db.execute("UPDATE ride.rides SET status = 'CANCELLED', cancelled_at = now(), cancel_reason = 'x' WHERE id = ?", near);
		result = body(demand.smart(hana, from, null));
		assertThat(reasons(result, far)).containsExactly("PICKUP_IN_WINDOW", "WALK_" + walk + "M");
		assertThat(tradeOffs(result, far)).containsExactly("LEAVES_10_MIN_LATER");
	}

	@Test
	void arriveByComparesTheDropoff() throws Exception {
		UUID id = demand.published(driver(), morning(1), 3);
		Instant wanted = morning(1).plusSeconds(RideFixtures.DURATION_S + 20 * 60);
		String result = body(demand.smart(hana,
				demand.criteria(0, 4, 1, window(wanted.minusSeconds(3600), wanted, "ARRIVE_BY")), null));
		assertThat(reasons(result, id)).containsExactly("ARRIVES_IN_WINDOW");
		assertThat(tradeOffs(result, id)).containsExactly("ARRIVES_20_MIN_EARLIER");
	}

	@Test
	void conditionalRidesAndRidesOnTheirWaySayWhatTheyNeed() throws Exception {
		Instant soon = Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS);
		Driver driver = driver();
		UUID conditional = demand.publish(driver, with(ride(driver, demand.route, soon, 4),
				"\"departureCommitment\":\"CONDITIONAL\",\"minimumPassengers\":3"));
		UUID underWay = demand.published(driver(), soon, 3);
		demand.leave(underWay);
		String wanted = demand.criteria(1, 4, 1, window(Instant.now(), soon.plusSeconds(3600), "LEAVE_AFTER"));
		String result = body(demand.smart(hana, wanted, null));
		assertThat(ids(result)).containsExactlyInAnyOrder(conditional.toString(), underWay.toString());
		assertThat(tradeOffs(result, conditional)).hasSize(2).last().isEqualTo("ONLY_WITH_3_RIDERS");
		assertThat(tradeOffs(result, underWay)).hasSize(2).last().isEqualTo("NEEDS_DRIVER_APPROVAL");
		// Three seats would be enough for it to leave.
		String three = body(demand.smart(hana, wanted.replace("\"seats\":1", "\"seats\":3"), null));
		assertThat(reasons(three, conditional)).contains("FILLS_MINIMUM");
	}

	@Test
	void atMostThreeTradeOffsTheMostImportantFirst() throws Exception {
		Instant soon = Instant.now().plus(Duration.ofHours(1)).truncatedTo(ChronoUnit.SECONDS);
		UUID cheap = demand.published(driver(), soon, 3);
		Driver driver = driver();
		// Collects only 300 m away, on a longer road, and is under way.
		demand.move(demand.stop(1), 0, 300);
		UUID far = demand.publish(driver, with(
				ride(driver, demand.route, soon, 3).replace(demand.route.versionId().toString(), longer().toString()),
				RideFixtures.locations(RideFixtures.location(demand.stop(1), true, false, true),
						RideFixtures.location(demand.stop(4), false, true, false))));
		demand.leave(far);
		String result = body(demand.smart(hana,
				demand.criteria(0, 4, 1, window(Instant.now(), soon.plusSeconds(3600), "LEAVE_AFTER")), null));
		assertThat(ids(result)).contains(cheap.toString());
		assertThat(tradeOffs(result, far)).hasSize(3)
			.satisfiesExactly(time -> assertThat(time).matches("LEAVES_\\d+_MIN_LATER"),
					walk -> assertThat(walk).matches("WALK_\\d{3}M"), fare -> assertThat(fare).matches("COSTS_\\d+_MORE"));
	}

	@Test
	void driversWhoLeaveOnTimeComeFirstInBothSearches() throws Exception {
		UUID late = demand.published(driver(), morning(1), 3);
		UUID unknown = demand.published(driver(), morning(1), 3);
		UUID reliable = demand.published(driver(), morning(1), 3);
		demand.history(late, 20, 1, Duration.ofMinutes(6));
		// Nine of ten on time, just; what is older than 90 days does not count.
		demand.history(reliable, 9, 1, Duration.ofMinutes(5));
		demand.history(reliable, 1, 2, Duration.ofMinutes(30));
		demand.history(reliable, 20, 91, Duration.ofMinutes(30));
		// Too few to say anything.
		demand.history(unknown, 9, 91, Duration.ZERO);

		String result = body(demand.smart(hana, criteria, null));
		assertThat(ids(result)).containsExactly(reliable.toString(), unknown.toString(), late.toString());
		assertThat(ids(body(demand.browse(hana, criteria)))).isEqualTo(ids(result));
		assertThat(reasons(result, reliable)).contains("RELIABLE_DRIVER");
		assertThat(reasons(result, unknown)).doesNotContain("RELIABLE_DRIVER");
		assertThat(reasons(result, late)).doesNotContain("RELIABLE_DRIVER");
		assertThat(body(demand.browse(hana, criteria))).doesNotContain("RELIABLE_DRIVER");
	}

	@Test
	void pagesKeepTheOrderAndTheScoresOfTheFirst() throws Exception {
		for (int i = 0; i < 5; i++) {
			demand.published(driver(), morning(1).plusSeconds(i * 600), 3);
		}
		String whole = body(demand.smart(hana, criteria, null));
		String first = body(demand.smart(hana, criteria, "\"limit\":2"));
		List<String> seen = new ArrayList<>(ids(first));
		List<Double> scores = new ArrayList<>(scores(first));
		// The best one fills up meanwhile: it is not repeated, and nobody else becomes the best match.
		db.execute("UPDATE ride.ride_segments SET seats_reserved = capacity_seats WHERE ride_id = ?::uuid", seen.getFirst());
		String page = first;
		while (page.contains("nextCursor")) {
			page = body(demand.smart(hana, criteria, cursor(page, 2)).andExpect(status().isOk())
				.andExpect(jsonPath("$.searchId").value(searchId(first))));
			assertThat(page).doesNotContain("BEST_MATCH");
			seen.addAll(ids(page));
			scores.addAll(scores(page));
		}
		assertThat(seen).isEqualTo(ids(whole));
		assertThat(scores).isEqualTo(scores(whole));

		// A cursor belongs to its criteria, its user and its kind of search.
		String cursor = cursor(first, 2);
		demand.smart(hana, demand.criteria(0, 3, 1, null), cursor).andExpect(status().isBadRequest());
		demand.smart(demand.passenger(), criteria, cursor).andExpect(status().isBadRequest());
		demand.send(hana, post("/v1/rides/search"),
				"{\"criteria\":" + criteria + "," + cursor + "}")
			.andExpect(status().isBadRequest());
	}

	@Test
	void thePassengerChoosesTheOrder() throws Exception {
		Driver[] drivers = { driver(), driver(), driver() };
		UUID first = demand.published(drivers[0], morning(1), 3);
		UUID dearer = demand.publish(drivers[1], ride(drivers[1], demand.route, morning(1).plusSeconds(1200), 2)
			.replace(demand.route.versionId().toString(), longer().toString()));
		UUID last = demand.published(drivers[2], morning(1).plusSeconds(2400), 4);
		rated(drivers[1], 4);
		rated(drivers[2], 5);
		Map<String, List<UUID>> orders = Map.of("BEST_MATCH", List.of(first, last, dearer), "EARLIEST",
				List.of(first, dearer, last), "CHEAPEST", List.of(first, last, dearer), "TOP_RATED",
				List.of(last, dearer, first), "MOST_SEATS", List.of(last, first, dearer));
		List<String> best = ids(body(demand.smart(hana, criteria, null)));
		for (var order : orders.entrySet()) {
			String sort = "\"sort\":\"" + order.getKey() + "\"";
			String found = body(demand.smart(hana, criteria, sort).andExpect(status().isOk())
				.andExpect(jsonPath("$.rideCount").value(3)));
			assertThat(ids(found)).as(order.getKey())
				.isEqualTo(order.getKey().equals("BEST_MATCH") ? best : order.getValue().stream().map(UUID::toString).toList());
			// Best is best, wherever it stands.
			assertThat(reasons(found, UUID.fromString(best.getFirst()))).contains("BEST_MATCH");
			assertThat(ids(body(demand.send(hana, post("/v1/rides/search"),
					"{\"criteria\":" + criteria + ",\"tab\":\"SCHEDULED\"," + sort + "}"))))
				.isEqualTo(ids(found));
		}
		demand.smart(hana, criteria, "\"sort\":\"NEAREST\"").andExpect(status().isBadRequest());

		String most = "\"sort\":\"MOST_SEATS\",";
		String page = body(demand.smart(hana, criteria, most + "\"limit\":1")
			.andExpect(jsonPath("$.items[0].seatsTotal").value(4))
			.andExpect(jsonPath("$.items[0].seatsAvailable").value(4))
			.andExpect(jsonPath("$.items[0].waitMinutes").value(3))
			.andExpect(jsonPath("$.items[0].driver.rating").value(5.0))
			.andExpect(jsonPath("$.items[0].driver.ratingCount").value(5)));
		demand.smart(hana, criteria, cursor(page, 1)).andExpect(status().isBadRequest());
		// Its order stays; how many there are is counted again.
		db.execute("UPDATE ride.ride_segments SET seats_reserved = 3 WHERE ride_id = ?", last);
		db.execute("UPDATE ride.ride_segments SET seats_reserved = capacity_seats WHERE ride_id = ?", dearer);
		demand.smart(hana, criteria, most + cursor(page, 1))
			.andExpect(jsonPath("$.rideCount").value(2))
			.andExpect(jsonPath("$.items[0].rideId").value(first.toString()))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		assertThat(ids(body(again(hana, searchId(page), "")))).containsExactly(first.toString(), last.toString());
	}

	@Test
	void aSearchCanBeRunAgain() throws Exception {
		demand.published(driver(), morning(1), 3);
		String first = body(demand.smart(hana, criteria, null));
		UUID better = demand.published(driver(), morning(1), 3);
		demand.history(better, 20, 1, Duration.ZERO);

		String again = body(again(hana, searchId(first), "").andExpect(status().isOk()));
		assertThat(searchId(again)).isNotEqualTo(searchId(first));
		assertThat(ids(again)).hasSize(2).first().isEqualTo(better.toString());
		assertThat(reasons(again, better)).contains("BEST_MATCH", "RELIABLE_DRIVER");
		assertThat(path(again)).isEqualTo("SMART_SEARCH");

		String page = body(again(hana, searchId(first), "?limit=1").andExpect(jsonPath("$.items.length()").value(1)));
		String next = body(again(hana, searchId(page), "?limit=1&cursor=" + JsonPath.read(page, "$.nextCursor"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.searchId").value(searchId(page))));
		assertThat(ids(next)).containsExactly(ids(again).getLast());

		again(demand.passenger(), searchId(first), "").andExpect(status().isNotFound());
		again(hana, searchId(body(demand.browse(hana, criteria))), "").andExpect(status().isNotFound());
		again(hana, UUID.randomUUID().toString(), "").andExpect(status().isNotFound());
		again(hana, searchId(first), "?limit=51").andExpect(status().isBadRequest());
		db.execute("UPDATE demand.match_searches SET criteria = replace(criteria::text, ?, ?)::jsonb WHERE id = ?::uuid",
				morning(1).toString().substring(0, 10), "2026-01-05", searchId(first));
		again(hana, searchId(first), "").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("criteria.window.end"));
	}

	@Test
	void anEmptyResultSuggestsAnAlertFirst() throws Exception {
		demand.smart(hana, demand.criteria(4, 0, 1, null), null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.emptyState.actions", contains("CREATE_ROUTE_ALERT", "WIDEN_WINDOW", "INCREASE_WALK")));
		demand.smart(hana, DemandFixtures.criteria(demand.point(4, 0), DemandFixtures.place(demand.stop(0)), 1, null), null)
			.andExpect(jsonPath("$.emptyState.actions", contains("WIDEN_WINDOW", "INCREASE_WALK")));
		demand.smart(hana, demand.criteria(0, 0, 1, null), null).andExpect(status().isBadRequest());
	}

	@Test
	void theNumberOfQueriesDoesNotGrowWithTheResults() throws Exception {
		demand.published(driver(), morning(1), 3);
		int one = queries.of(() -> demand.smart(hana, criteria, null).andExpect(jsonPath("$.items.length()").value(1)));
		for (int i = 1; i < 6; i++) {
			demand.published(driver(), morning(1).plusSeconds(i * 420), 3);
		}
		int six = queries.of(() -> demand.smart(hana, criteria, null).andExpect(jsonPath("$.items.length()").value(6)));
		assertThat(six).isEqualTo(one).isLessThanOrEqualTo(35);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private Driver driver() {
		return demand.rides.driver();
	}

	/** As many times as it takes for passengers to see an average. */
	private void rated(Driver driver, int stars) throws Exception {
		UUID booking = demand.booked(demand.passenger(), demand.published(driver, morning(5), 3), 0, 4, 1);
		for (int i = 0; i < 5; i++) {
			db.execute("INSERT INTO safety.ratings (id, booking_id, rater_user_id, ratee_user_id, stars, created_at) "
							+ "VALUES (?, ?, ?, ?, ?, now() - interval '1 day')",
					UUID.randomUUID(), booking, demand.passenger().id(), driver.id(), stars);
		}
	}

	/** The same stops on a road twice as long. */
	private UUID longer() {
		Route other = demand.rides.route();
		UUID version = demand.rides.version(other.id(), 2, demand.route.places());
		db.execute("UPDATE geo.route_locations SET offset_m = offset_m * 2 WHERE route_version_id = ?", version);
		return version;
	}

	private int fare(UUID ride) {
		return db.resultQuery("SELECT full_route_fare_minor FROM ride.rides WHERE id = ?", ride).fetchOne(0, Integer.class);
	}

	private String path(String page) {
		return db.fetchValue("SELECT path FROM demand.match_searches WHERE id = ?::uuid", searchId(page)).toString();
	}

	private ResultActions again(Passenger who, String searchId, String query) throws Exception {
		return demand.send(who, get("/v1/rides/smart-search/" + searchId + query), "");
	}

	private static String cursor(String page, int limit) {
		return "\"limit\":" + limit + ",\"cursor\":\"" + JsonPath.read(page, "$.nextCursor") + "\"";
	}

	private static String searchId(String page) {
		return JsonPath.read(page, "$.searchId");
	}

	private static List<String> ids(String page) {
		return JsonPath.read(page, "$.items[*].rideId");
	}

	private static List<Double> scores(String page) {
		return JsonPath.<List<Number>>read(page, "$.items[*].score").stream().map(Number::doubleValue).toList();
	}

	private static List<String> reasons(String page, UUID ride) {
		return codes(page, ride, "reasons");
	}

	private static List<String> tradeOffs(String page, UUID ride) {
		return codes(page, ride, "tradeOffs");
	}

	private static List<String> codes(String page, UUID ride, String member) {
		return JsonPath.<List<List<String>>>read(page, "$.items[?(@.rideId == '" + ride + "')]." + member).getFirst();
	}

}
