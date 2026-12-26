package com.condoride.api.demand.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.demand.QueryCount;
import com.condoride.api.demand.application.DemandFixtures.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.demand.application.DemandFixtures.window;
import static com.condoride.api.ride.application.RideFixtures.addis;
import static com.condoride.api.ride.application.RideFixtures.body;
import static com.condoride.api.ride.application.RideFixtures.morning;
import static com.condoride.api.ride.application.RideFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Who still needs a ride in the peak hours of a route, and what passengers, drivers and operations see of it
 * (technical design §9.7). The route has two peak windows, both tomorrow: 06:30–09:00 and 17:00–19:30.
 */
@IntegrationTest
class PeakDemandTests {

	private static final int EVERY_DAY = 127;

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	QueryCount queries;

	private DemandFixtures demand;

	private Instant morningStart;

	private Instant morningEnd;

	private Instant eveningStart;

	@BeforeEach
	void setUp() {
		demand = new DemandFixtures(mvc, db, tokens);
		LocalDate tomorrow = today().plusDays(1);
		morningStart = addis(tomorrow, "06:30");
		morningEnd = addis(tomorrow, "09:00");
		eveningStart = addis(tomorrow, "17:00");
		peak("06:30", "09:00");
		peak("17:00", "19:30");
	}

	// ------------------------------------------------------------------------------------------------ counting

	@Test
	void aPersonCountsOnceWithTheMostSeatsAskedFor() throws Exception {
		Passenger hana = demand.passenger();
		looksInTheMorning(hana, 1);
		looksInTheMorning(hana, 3);
		looksInTheMorning(hana, 2);
		looksInTheMorning(demand.passenger(), 1);
		// Also when nothing was searched: an alert is a wish that stands.
		demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", "\"seats\":2"));
		demand.saved(demand.passenger(), demand.alert(1, 3, EVERY_DAY, "07:00", "08:00", "\"seats\":2"));
		assertThat(row(0, "peopleWaiting")).isEqualTo(3);
		assertThat(row(0, "seatsWanted")).isEqualTo(6);
		assertThat(row(0, "seatsShort")).isEqualTo(6);
		assertThat(row(1, "peopleWaiting")).isZero();
	}

	@Test
	void onlyTheRightWayTimeAndDayCount() throws Exception {
		Passenger hana = demand.passenger();
		// The other direction, a time between the peaks, and days that are not tomorrow.
		demand.browse(hana, demand.criteria(4, 0, 1, window(morningStart, morningEnd, "LEAVE_AFTER")));
		demand.browse(hana, demand.criteria(0, 4, 1, window(morningEnd, eveningStart, "LEAVE_AFTER")));
		int otherDays = EVERY_DAY & ~(1 << (today().plusDays(1).getDayOfWeek().getValue() - 1));
		demand.saved(hana, demand.alert(0, 4, otherDays, "07:00", "08:00", null));
		demand.saved(hana, demand.alert(4, 0, EVERY_DAY, "07:00", "08:00", null));
		UUID off = demand.saved(hana, demand.alert(1, 3, EVERY_DAY, "07:00", "08:00", null));
		db.execute("UPDATE passenger.saved_routes SET alerts_enabled = false WHERE id = ?", off);
		assertThat(row(0, "peopleWaiting")).isZero();
		assertThat(row(1, "peopleWaiting")).isZero();
	}

	@Test
	void aLongWindowBelongsToTheFirstPeakItTouches() throws Exception {
		demand.browse(demand.passenger(),
				demand.criteria(0, 4, 1, window(morningStart.minusSeconds(3600), eveningStart.plusSeconds(3600), "LEAVE_AFTER")))
			.andExpect(status().isOk());
		demand.saved(demand.passenger(), demand.alert(0, 4, EVERY_DAY, "08:30", "18:00", null));
		assertThat(row(0, "peopleWaiting")).isEqualTo(2);
		assertThat(row(1, "peopleWaiting")).isZero();
	}

	@Test
	void aWalkToTheStopIsPartOfTheWay() throws Exception {
		Passenger hana = demand.passenger();
		UUID near = demand.placeNear(0, 300);
		UUID far = demand.placeNear(0, 1500);
		demand.saved(hana, DemandFixtures.alert(far, demand.stop(4), EVERY_DAY, "07:00", "08:00", null));
		assertThat(row(0, "peopleWaiting")).isZero();
		demand.saved(hana, DemandFixtures.alert(near, demand.stop(4), EVERY_DAY, "07:00", "08:00", null));
		assertThat(row(0, "peopleWaiting")).isEqualTo(1);
		demand.browse(demand.passenger(), DemandFixtures.criteria(demand.point(1, 300), DemandFixtures.place(demand.stop(4)), 1,
				window(morningStart, morningEnd, "LEAVE_AFTER")));
		assertThat(row(0, "peopleWaiting")).isEqualTo(2);
	}

	@Test
	void whoeverHasABookingAtThatTimeWaitsNoMore() throws Exception {
		Passenger hana = demand.passenger();
		UUID ride = demand.published(demand.rides.driver(), morning(1), 4);
		looksInTheMorning(hana, 2);
		demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "17:00", "18:00", null));
		looksInTheMorning(demand.passenger(), 1);
		assertThat(row(0, "peopleWaiting")).isEqualTo(2);
		assertThat(row(0, "seatsFree")).isEqualTo(4);
		assertThat(row(0, "seatsShort")).isZero();

		// Only on one section: the fullest one decides how many are free.
		UUID booking = demand.booked(hana, ride, 1, 2, 2);
		assertThat(row(0, "peopleWaiting")).isEqualTo(1);
		assertThat(row(0, "trips")).isEqualTo(1);
		assertThat(row(0, "seatsOffered")).isEqualTo(4);
		assertThat(row(0, "seatsFree")).isEqualTo(2);
		assertThat(row(1, "peopleWaiting")).as("still needs one in the evening").isEqualTo(1);

		demand.completed(booking);
		assertThat(row(0, "peopleWaiting")).as("has made the journey").isEqualTo(1);
		db.execute("UPDATE booking.bookings SET status = 'CONFIRMED', boarded_at = NULL, boarding_method = NULL, "
				+ "dropped_off_at = NULL, cash_collection_status = 'PENDING' WHERE id = ?", booking);
		demand.cancelled(hana, booking);
		assertThat(row(0, "peopleWaiting")).isEqualTo(2);
	}

	@Test
	void tripsOfAnOlderVersionCountAndCancelledOnesDoNot() throws Exception {
		demand.published(demand.rides.driver(), morning(1), 3);
		UUID cancelled = demand.published(demand.rides.driver(), morning(1), 4);
		db.execute("UPDATE ride.rides SET status = 'CANCELLED', cancelled_at = now(), cancel_reason = 'x' WHERE id = ?",
				cancelled);
		demand.published(demand.rides.driver(), morningEnd.plusSeconds(900), 4);
		demand.rides.version(demand.route.id(), 2, demand.route.places());
		assertThat(row(0, "trips")).isEqualTo(1);
		assertThat(row(0, "seatsOffered")).isEqualTo(3);
	}

	// ------------------------------------------------------------------------------------------------ passengers

	@Test
	void passengersSeeHowManyOthersLookOnlyFromThreeOn() throws Exception {
		Passenger hana = demand.passenger();
		looksInTheMorning(hana, 1);
		looksInTheMorning(demand.passenger(), 1);
		looksInTheMorning(demand.passenger(), 4);
		// Hana does not count: there are only two others.
		peak(hana).andExpect(jsonPath("$.next.start").value(morningStart.toString()))
			.andExpect(jsonPath("$.next.end").value(morningEnd.toString()))
			.andExpect(jsonPath("$.next.peopleLooking").doesNotExist());
		peak(demand.passenger()).andExpect(jsonPath("$.next.peopleLooking").value(3));
	}

	@Test
	void aRouteWithoutPeakHoursHasNoNextOne() throws Exception {
		db.execute("DELETE FROM geo.route_peak_windows WHERE route_id = ?", demand.route.id());
		peak(demand.passenger()).andExpect(jsonPath("$.next").doesNotExist());
		db.execute("UPDATE geo.routes SET status = 'PAUSED' WHERE id = ?", demand.route.id());
		demand.send(demand.passenger(), get("/v1/routes/" + demand.route.id() + "/peak"), "")
			.andExpect(status().isNotFound());
	}

	// ------------------------------------------------------------------------------------------------ drivers

	@Test
	void aDriverIsAskedWhereSeatsAreMissing() throws Exception {
		Driver driver = regular();
		assertThat(prompts(driver)).as("nobody waits").isEmpty();
		waiting(3, 2);
		String prompt = "$[?(@.route.id == '" + demand.route.id() + "')]";
		String found = prompted(driver);
		assertThat(JsonPath.<List<Integer>>read(found, prompt + ".peopleWaiting")).containsExactly(3);
		assertThat(JsonPath.<List<Integer>>read(found, prompt + ".seatsShort")).containsExactly(6);
		assertThat(JsonPath.<List<String>>read(found, prompt + ".suggestedDepartureAt"))
			.containsExactly(morningStart.toString());
		// The car has 4 seats: 4 of the 6 riders, over the whole route, less 10 % commission.
		assertThat(JsonPath.<List<Integer>>read(found, prompt + ".estimate.riders")).containsExactly(4);
		assertThat(JsonPath.<List<Integer>>read(found, prompt + ".estimate.driverNet.amountMinor").getFirst()).isPositive();

		// Enough seats, from somebody else.
		demand.published(demand.rides.driver(), morning(1), 4);
		assertThat(JsonPath.<List<Integer>>read(prompted(driver), prompt + ".seatsShort")).containsExactly(2);
		demand.published(demand.rides.driver(), morning(1), 4);
		assertThat(prompts(driver)).isEmpty();
	}

	@Test
	void aDriverWhoDrivesThenOrMayNotPublishIsNotAsked() throws Exception {
		waiting(4, 4);
		Driver busy = regular();
		assertThat(prompts(busy)).hasSize(1);
		demand.published(busy, morning(1), 1);
		assertThat(prompts(busy)).isEmpty();

		Driver expired = regular();
		demand.rides.setExpiry(expired.id(), "THIRD_PARTY_INSURANCE", today());
		assertThat(prompts(expired)).isEmpty();

		Driver withoutCar = regular();
		db.execute("UPDATE fleet.vehicles SET status = 'SUSPENDED', suspension_reason = 'x' WHERE id = ?", withoutCar.vehicle());
		assertThat(prompts(withoutCar)).isEmpty();

		Driver late = regular();
		demand.rides.serviceWindow(demand.route, today().plusDays(1).getDayOfWeek().getValue(), "10:00", "20:00");
		assertThat(prompts(late)).as("no trips can start then").isEmpty();
	}

	@Test
	void aDriversOwnWishAndTwoPeopleAreNoReason() throws Exception {
		Driver driver = regular();
		waiting(2, 3);
		looksInTheMorning(new Passenger(driver.id(), driver.bearer()), 4);
		assertThat(prompts(driver)).isEmpty();
	}

	// ------------------------------------------------------------------------------------------------ operations

	@Test
	void theReportAddsUpAndPutsTheMostSeatsShortFirst() throws Exception {
		waiting(2, 3);
		int before = JsonPath.read(report(), "$.peopleWaiting");
		Passenger both = demand.passenger();
		demand.saved(both, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		demand.saved(both, demand.alert(0, 4, EVERY_DAY, "17:00", "18:00", null));
		demand.published(demand.rides.driver(), eveningStart, 4);
		String report = report();
		List<Integer> lacking = JsonPath.read(report, "$.items[*].seatsShort");
		assertThat(lacking).isSortedAccordingTo((a, b) -> b - a);
		assertThat(row(0, "peopleWaiting")).isEqualTo(3);
		assertThat(row(1, "peopleWaiting")).isEqualTo(1);
		assertThat(JsonPath.<Integer>read(report, "$.peopleWaiting")).as("one person more").isEqualTo(before + 1);
		assertThat(JsonPath.<Integer>read(report, "$.seatsFree"))
			.isEqualTo(JsonPath.<List<Integer>>read(report, "$.items[*].seatsFree").stream().mapToInt(n -> n).sum());
		assertThat(JsonPath.<Integer>read(report, "$.shortWindows"))
			.isEqualTo((int) lacking.stream().filter(seats -> seats > 0).count());
		assertThat(report).doesNotContain("passengerId", "userId", "phone");
	}

	@Test
	void theReportCoversThirtyDaysBackAndTwoWeeksAhead() throws Exception {
		assertThat(JsonPath.<String>read(body(admin("ANALYST", "/peak").andExpect(status().isOk())), "$.date"))
			.isEqualTo(today().toString());
		admin("ANALYST", "/peak?date=" + today().minusDays(30)).andExpect(status().isOk());
		admin("ANALYST", "/peak?date=" + today().plusDays(14)).andExpect(status().isOk());
		admin("ANALYST", "/peak?date=" + today().minusDays(31)).andExpect(status().isBadRequest());
		admin("ANALYST", "/peak?date=" + today().plusDays(15)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("date"));
		admin("ANALYST", "/peak?date=soon").andExpect(status().isBadRequest());
	}

	@Test
	void onlyOperationsAndAnalystsSeeDemand() throws Exception {
		for (String path : List.of("/peak", "/unmet")) {
			admin("PLATFORM_ADMIN", path).andExpect(status().isOk());
			admin("OPERATIONS_MANAGER", path).andExpect(status().isOk());
			admin("ANALYST", path).andExpect(status().isOk());
			admin("FINANCE_OFFICER", path).andExpect(status().isForbidden());
			demand.send(demand.passenger(), get("/admin/v1/demand" + path), "").andExpect(status().isUnauthorized());
		}
		demand.send(demand.passenger(), get("/v1/driver/demand"), "").andExpect(status().isForbidden());
	}

	@Test
	void anAlertIsUnmetUntilARideSuitsIt() throws Exception {
		List<Passenger> people = passengers(3);
		int day = 1 << (today().plusDays(1).getDayOfWeek().getValue() - 1);
		demand.saved(people.get(0), demand.alert(0, 4, day, "06:30", "07:30", null));
		demand.saved(people.get(1), demand.alert(0, 4, day, "07:00", "08:00", "\"seats\":2"));
		demand.saved(people.get(2), demand.alert(0, 4, EVERY_DAY, "18:00", "19:00", null));
		String unmet = unmet();
		assertThat(alerts(unmet, "people")).containsExactly(3);
		assertThat(alerts(unmet, "seats")).containsExactly(4);
		assertThat(alerts(unmet, "daysOfWeek")).containsExactly(EVERY_DAY);
		assertThat(alerts(unmet, "windowStart")).containsExactly("06:30");
		assertThat(alerts(unmet, "windowEnd")).containsExactly("19:00");
		assertThat(alerts(unmet, "routes[*].id")).containsExactly(demand.route.id().toString());

		// One seat at 07:00: right for the first, too few for the second, too early for the third.
		demand.published(demand.rides.driver(), morning(1), 1);
		unmet = unmet();
		assertThat(alerts(unmet, "people")).containsExactly(2);
		assertThat(alerts(unmet, "windowStart")).containsExactly("07:00");
	}

	@Test
	void searchesBetweenPlacesThatNoRouteJoinsAreListed() throws Exception {
		// Against the direction of the only route here.
		String back = demand.criteria(4, 0, 1, null);
		for (Passenger person : passengers(3)) {
			demand.browse(person, back).andExpect(status().isOk());
			demand.browse(person, back).andExpect(status().isOk());
			looksInTheMorning(person, 1);
		}
		String way = "$.searches[?(@.origin.placeId == '%s' && @.destination.placeId == '%s')].people";
		assertThat(JsonPath.<List<Integer>>read(unmet(), way.formatted(demand.stop(4), demand.stop(0)))).containsExactly(3);
		assertThat(JsonPath.<List<Integer>>read(unmet(), way.formatted(demand.stop(0), demand.stop(4)))).isEmpty();

		// A route in that direction has been opened since.
		UUID opened = demand.rides.route().id();
		db.execute("DELETE FROM geo.route_locations WHERE route_version_id IN "
				+ "(SELECT id FROM geo.route_versions WHERE route_id = ?)", opened);
		db.execute("DELETE FROM geo.route_versions WHERE route_id = ?", opened);
		demand.rides.version(opened, 1, demand.route.places().reversed());
		assertThat(JsonPath.<List<Integer>>read(unmet(), way.formatted(demand.stop(4), demand.stop(0)))).isEmpty();
	}

	@Test
	void theStatementsDoNotGrowWithThePeopleOrTheTrips() throws Exception {
		waiting(1, 1);
		demand.published(demand.rides.driver(), morning(1), 2);
		int few = queries.of(this::report);
		waiting(6, 1);
		for (Passenger person : passengers(6)) {
			demand.saved(person, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		}
		for (int i = 0; i < 4; i++) {
			demand.published(demand.rides.driver(), morning(1).plusSeconds(i * 300), 2);
		}
		// Minting the token of a new staff member takes the same few each time.
		assertThat(queries.of(this::report)).isEqualTo(few).isLessThanOrEqualTo(30);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private void peak(String start, String end) {
		db.execute("UPDATE geo.routes SET own_peak_hours = true WHERE id = ?", demand.route.id());
		db.execute("INSERT INTO geo.route_peak_windows (route_id, weekday, starts_at, ends_at) "
				+ "VALUES (?, ?::smallint, ?::time, ?::time)", demand.route.id(),
				today().plusDays(1).getDayOfWeek().getValue(), start, end);
	}

	private ResultActions looksInTheMorning(Passenger who, int seats) throws Exception {
		return demand.browse(who, demand.criteria(0, 4, seats, window(morningStart, morningEnd, "LEAVE_AFTER")))
			.andExpect(status().isOk());
	}

	private void waiting(int people, int seats) throws Exception {
		for (Passenger person : passengers(people)) {
			looksInTheMorning(person, seats);
		}
	}

	private List<Passenger> passengers(int count) {
		List<Passenger> people = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			people.add(demand.passenger());
		}
		return people;
	}

	private ResultActions peak(Passenger who) throws Exception {
		return demand.send(who, get("/v1/routes/" + demand.route.id() + "/peak"), "").andExpect(status().isOk());
	}

	/** Has driven this route lately, so that it goes before the routes of other tests. */
	private Driver regular() throws Exception {
		Driver driver = demand.rides.driver();
		UUID ride = demand.published(driver, morning(3), 2);
		demand.history(ride, 1, 5, Duration.ZERO);
		return driver;
	}

	private String prompted(Driver driver) throws Exception {
		return body(demand.rides.as(driver, get("/v1/driver/demand"), "").andExpect(status().isOk()));
	}

	/** Those about the route of this test. */
	private List<Object> prompts(Driver driver) throws Exception {
		return JsonPath.read(prompted(driver), "$[?(@.route.id == '" + demand.route.id() + "')]");
	}

	private ResultActions admin(String role, String path) throws Exception {
		return mvc.perform(get("/admin/v1/demand" + path).header(HttpHeaders.AUTHORIZATION,
				new StaffTokens(db, tokens).staffToken(role)));
	}

	private String report() throws Exception {
		return body(admin("ANALYST", "/peak?date=" + today().plusDays(1)).andExpect(status().isOk()));
	}

	/** @param window 0 for the morning, 1 for the evening */
	private int row(int window, String member) throws Exception {
		return JsonPath.<List<Integer>>read(report(), "$.items[?(@.route.id == '%s' && @.start == '%s')].%s".formatted(
				demand.route.id(), window == 0 ? morningStart : eveningStart, member))
			.getFirst();
	}

	private String unmet() throws Exception {
		return body(admin("ANALYST", "/unmet").andExpect(status().isOk()));
	}

	private List<Object> alerts(String unmet, String member) {
		return JsonPath.read(unmet, "$.alerts[?(@.origin.placeId == '%s' && @.destination.placeId == '%s')].%s"
			.formatted(demand.stop(0), demand.stop(4), member));
	}

}
