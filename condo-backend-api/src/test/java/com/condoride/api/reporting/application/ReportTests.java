package com.condoride.api.reporting.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.booking.application.BookingFigures;
import com.condoride.api.demand.application.RoutesWanted;
import com.condoride.api.geo.application.PeakHours;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.reporting.application.ReportViews.Figures;
import com.condoride.api.reporting.application.ReportViews.Hour;
import com.condoride.api.reporting.application.ReportViews.Moment;
import com.condoride.api.reporting.application.ReportViews.Overview;
import com.condoride.api.reporting.application.ReportViews.ReportDay;
import com.condoride.api.reporting.application.ReportViews.ReportTime;
import com.condoride.api.reporting.application.ReportViews.RouteReport;
import com.condoride.api.reporting.application.RouteReports.ReportQuery;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideFigures;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.ride.application.RideFixtures.addis;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What operations read about trips, seats, demand and money (AC-26), for days of which only these tests have trips. */
@IntegrationTest
class ReportTests {

	/** Every test has weeks of its own, on a Wednesday. */
	private static LocalDate free = LocalDate.of(2021, 1, 6);

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	TripFacts facts;

	@Autowired
	RouteCatalog routes;

	@Autowired
	PeakHours peakHours;

	@Autowired
	RoutesWanted wanted;

	@Autowired
	RideFigures rides;

	@Autowired
	BookingFigures bookings;

	private ReportFixtures fixtures;

	/** 10:00 is now. */
	private LocalDate today;

	private RouteReports reports;

	private Dashboard dashboard;

	@BeforeEach
	void setUp() {
		fixtures = new ReportFixtures(mvc, db, tokens);
		today = free;
		free = free.plusWeeks(8);
		Clock clock = Clock.fixed(at(0, "10:00"), TimeConfig.ADDIS_ABABA);
		reports = new RouteReports(facts, routes, peakHours, kept(at(-60, "00:00")), clock);
		dashboard = new Dashboard(rides, bookings, routes, peakHours, clock);
	}

	/** Searches as stored, of which those before this moment may be gone. */
	private RoutesWanted kept(Instant since) {
		RoutesWanted known = mock(RoutesWanted.class);
		when(known.completeSince()).thenReturn(since);
		when(known.between(any(), any()))
			.thenAnswer(call -> wanted.between(call.getArgument(0), call.getArgument(1)));
		return known;
	}

	private Instant at(int days, String time) {
		return addis(today.plusDays(days), time);
	}

	private RouteReport report(int from, int to, UUID community, ReportTime time) {
		return reports.report(new ReportQuery(today.plusDays(from), today.plusDays(to), community, null, time));
	}

	private RouteReport report(int from, int to) {
		return report(from, to, null, ReportTime.ALL);
	}

	/** 4 seats at 07:30: 2 went the whole way, 1 did not come, 1 cancelled; the way back at 17:30 was called off. */
	private final class Day {

		final Published there;

		final Published back;

		final long fares;

		Day(int day) throws Exception {
			there = fixtures.trip(4);
			back = fixtures.another(there, 3);
			fixtures.direction(back, "RETURN");
			UUID two = fixtures.booked(there, 0, 4, 2);
			UUID absent = fixtures.booked(there, 1, 2, 1);
			UUID changedMind = fixtures.booked(there, 0, 1, 1);
			UUID disappointed = fixtures.booked(back, 0, 4, 1);
			fixtures.moved(there, at(day, "07:30"));
			fixtures.moved(back, at(day, "17:30"));
			fixtures.carried(two);
			fixtures.left(absent, "NO_SHOW", null);
			fixtures.left(changedMind, "CANCELLED", at(day, "06:00"));
			fixtures.left(disappointed, "CANCELLED", at(day, "09:00"));
			fixtures.completed(there, at(day, "07:34"), at(day, "08:20"));
			fixtures.calledOff(back, at(day, "09:00"));
			fares = fixtures.fare(two);
			fixtures.settled(there, at(day, "08:20"), 2, fares, fares / 10, fares / 20);
		}

	}

	@Test
	void theFiguresOfTheTripsAddUp() throws Exception {
		Day day = new Day(-1);
		Figures total = report(-2, 0).total();
		assertThat(total).isEqualTo(new Figures(1, 1, 1, 2, 0, 1, 2, 4, 2, 50, 100, Money.etb(day.fares),
				Money.etb(day.fares / 2), Money.etb(day.fares / 20), Money.etb(day.fares - day.fares / 20), 0, 0));
	}

	@Test
	void everyWayAndEveryRouteHasItsOwnFigures() throws Exception {
		Day day = new Day(-1);
		RouteReport report = report(-2, 0);
		assertThat(report.directions()).extracting(way -> way.direction() + " " + way.figures().trips() + " "
				+ way.figures().tripsCalledOff() + " " + way.figures().seatFillPercent())
			.containsExactly("OUTBOUND 1 0 50", "RETURN 0 1 null");
		assertThat(report.routes())
			.extracting(route -> route.routeId() + " " + route.direction() + " " + route.figures().passengers() + " "
					+ route.figures().bookingsCancelled())
			.containsExactlyInAnyOrder(day.there.routeId() + " OUTBOUND 2 1", day.back.routeId() + " RETURN 0 1");
		assertThat(report.days()).containsExactly(new ReportDay(today.minusDays(2), 0, 0),
				new ReportDay(today.minusDays(1), 1, 2), new ReportDay(today, 0, 0));
	}

	@Test
	void theTimeBeforeEndsAtTheSameTimeOfTheDay() throws Exception {
		Published early = fixtures.trip(4);
		fixtures.moved(early, at(-2, "09:59"));
		Published late = fixtures.another(early, 4);
		fixtures.moved(late, at(-2, "10:00"));
		// Yesterday and today until 10:00, so the two days before until 10:00.
		RouteReport running = report(-1, 0);
		assertThat(running.beforeFrom()).isEqualTo(today.minusDays(3));
		assertThat(running.beforeTo()).isEqualTo(today.minusDays(2));
		assertThat(running.before().trips()).isEqualTo(1);
		assertThat(running.total().trips()).isZero();
		// A day that is over is compared with a whole day.
		assertThat(report(-1, -1).before().trips()).isEqualTo(2);
	}

	@Test
	void aCommunityHasItsRoutesAndThoseThatComeBack() throws Exception {
		Day day = new Day(-1);
		Published elsewhere = fixtures.trip(4);
		fixtures.moved(elsewhere, at(-1, "07:00"));
		UUID community = fixtures.community(day.there, day.back);
		assertThat(report(-2, 0).total().trips()).isEqualTo(2);
		assertThat(report(-2, 0, community, ReportTime.ALL).routes()).extracting(ReportViews.RouteFigures::routeId)
			.containsExactlyInAnyOrder(day.there.routeId(), day.back.routeId());
		assertThat(reports.report(new ReportQuery(today.minusDays(2), today, community, "MINIVAN", ReportTime.ALL))
			.routes()).isEmpty();
	}

	@Test
	void peakIsWhatTheRouteSays() throws Exception {
		Day day = new Day(-1);
		int weekday = today.minusDays(1).getDayOfWeek().getValue();
		db.execute("UPDATE geo.routes SET own_peak_hours = true WHERE id IN (?, ?)", day.there.routeId(),
				day.back.routeId());
		db.execute("INSERT INTO geo.route_peak_windows (route_id, weekday, starts_at, ends_at) VALUES (?, ?, '07:00', '07:30')",
				day.there.routeId(), (short) weekday);
		UUID person = fixtures.passenger();
		fixtures.searched(person, day.there, at(-1, "06:00"), at(-1, "07:00"), 1);
		fixtures.searched(person, day.back, at(-1, "06:00"), at(-1, "07:00"), 1);
		RouteReport peak = report(-2, 0, null, ReportTime.PEAK);
		assertThat(peak.total().trips()).isEqualTo(1);
		assertThat(peak.total().tripsCalledOff()).isZero();
		assertThat(peak.routes()).extracting(route -> route.figures().peopleLooking()).containsExactly(1);
		RouteReport quiet = report(-2, 0, null, ReportTime.OFF_PEAK);
		assertThat(quiet.total().trips()).isZero();
		assertThat(quiet.total().tripsCalledOff()).isEqualTo(1);
		assertThat(quiet.routes()).extracting(route -> route.figures().peopleLooking()).containsExactly(1);
	}

	@Test
	void whoLookedCountsOnceAndWhoFoundNothingOnSomeDayToo() throws Exception {
		Published there = fixtures.trip(4);
		Published back = fixtures.another(there, 4);
		fixtures.moved(there, at(-40, "07:00"));
		fixtures.moved(back, at(-40, "07:00"));
		UUID hana = fixtures.passenger();
		fixtures.searched(hana, there, at(-1, "07:00"), at(-1, "08:00"), 0);
		fixtures.searched(hana, there, at(0, "07:00"), at(0, "08:00"), 3);
		UUID sara = fixtures.passenger();
		// At last something on the same day.
		fixtures.searched(sara, there, at(-1, "07:00"), at(-1, "08:00"), 0);
		fixtures.searched(sara, there, at(-1, "07:00"), at(-1, "09:00"), 1);
		fixtures.searched(sara, back, at(-1, "17:00"), at(-1, "18:00"), 0);
		// Not in these days.
		fixtures.searched(fixtures.passenger(), there, at(-8, "07:00"), at(-8, "08:00"), 0);
		RouteReport report = report(-6, 0);
		assertThat(report.routes()).as("no trips, but wanted")
			.extracting(route -> route.routeId() + " " + route.figures().trips() + " " + route.figures().peopleLooking() + " "
					+ route.figures().peopleFoundNone())
			.containsExactlyInAnyOrder(there.routeId() + " 0 2 1", back.routeId() + " 0 1 1");
		assertThat(report.total().peopleLooking()).isEqualTo(2);
		assertThat(report.total().peopleFoundNone()).isEqualTo(1);
		assertThat(report.before().peopleLooking()).isNull();
		assertThat(report(-61, -10).total().peopleLooking()).as("searches from then may be gone").isNull();
	}

	@Test
	void todayIsComparedWithLastWeekAtTheSameTime() throws Exception {
		Published left = fixtures.trip(4);
		Published later = fixtures.another(left, 4);
		UUID one = fixtures.booked(left, 0, 4, 1);
		UUID two = fixtures.booked(later, 0, 2, 2);
		fixtures.moved(left, at(0, "09:50"));
		fixtures.started(left, at(0, "09:57"));
		fixtures.moved(later, at(0, "18:00"));
		fixtures.confirmed(one, at(-1, "20:00"));
		fixtures.confirmed(two, at(0, "09:00"));

		// Last week, as it was at 10:00: one trip was under way, another not yet called off, a seat not yet cancelled.
		Published past = fixtures.trip(4);
		Published calledOff = fixtures.another(past, 4);
		UUID three = fixtures.booked(past, 0, 4, 3);
		UUID kept = fixtures.booked(calledOff, 0, 4, 1);
		UUID tooLate = fixtures.booked(past, 0, 4, 1);
		fixtures.moved(past, at(-7, "09:30"));
		fixtures.completed(past, at(-7, "09:30"), at(-7, "10:10"));
		fixtures.moved(calledOff, at(-7, "17:00"));
		fixtures.calledOff(calledOff, at(-7, "12:00"));
		fixtures.confirmed(three, at(-8, "20:00"));
		fixtures.carried(three);
		fixtures.confirmed(kept, at(-8, "20:00"));
		fixtures.left(kept, "CANCELLED", at(-7, "12:00"));
		fixtures.confirmed(tooLate, at(-7, "10:01"));

		Overview overview = dashboard.overview();
		assertThat(overview.date()).isEqualTo(today);
		assertThat(overview.comparedWith()).isEqualTo(today.minusDays(7));
		assertThat(overview.now())
			.isEqualTo(new Moment(1, 3, Money.etb(fixtures.fare(one) + fixtures.fare(two)), 25, 0));
		assertThat(overview.before())
			.isEqualTo(new Moment(1, 4, Money.etb(fixtures.fare(three) + fixtures.fare(kept)), 100, 100));
	}

	@Test
	void aQuietDayHasNothingToDivideBy() {
		Overview overview = dashboard.overview();
		assertThat(overview.now()).isEqualTo(new Moment(0, 0, Money.etb(0), null, null));
		assertThat(report(-1, 0).routes()).isEmpty();
	}

	@Test
	void seatsStandInTheHourOfTheDeparture() throws Exception {
		Published morning = fixtures.trip(4);
		Published same = fixtures.another(morning, 3);
		Published night = fixtures.trip(4);
		fixtures.booked(morning, 0, 1, 2);
		fixtures.booked(morning, 2, 4, 1);
		fixtures.moved(morning, at(0, "07:05"));
		fixtures.moved(same, at(0, "07:59"));
		fixtures.moved(night, at(0, "23:30"));
		List<Hour> hours = dashboard.hours(null).hours();
		assertThat(hours).hasSize(18).extracting(Hour::hour).startsWith(5, 6, 7).endsWith(21, 23);
		Hour seven = hours.get(2);
		assertThat(seven.trips()).isEqualTo(2);
		assertThat(seven.seatsTaken()).as("on the fullest section").isEqualTo(2);
		assertThat(seven.seatsFree()).isEqualTo(5);
		assertThat(hours.get(1).trips()).isZero();
	}

	// ------------------------------------------------------------------------------------------------ over HTTP

	@Test
	void onlyOperationsPlatformAdministratorsAndAnalystsRead() throws Exception {
		StaffTokens staff = new StaffTokens(db, tokens);
		for (String role : List.of("OPERATIONS_MANAGER", "PLATFORM_ADMIN", "ANALYST")) {
			String bearer = staff.staffToken(role);
			for (String path : List.of("overview", "hours", "routes")) {
				read(bearer, path).andExpect(status().isOk());
			}
			// To narrow the report to one of them.
			mvc.perform(get("/admin/v1/communities").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isOk());
		}
		for (String path : List.of("overview", "hours", "routes")) {
			read(staff.staffToken("FINANCE_OFFICER", "SUPPORT_AGENT", "SAFETY_OFFICER", "VERIFICATION_OFFICER"), path)
				.andExpect(status().isForbidden());
		}
		mvc.perform(post("/admin/v1/communities").header(HttpHeaders.AUTHORIZATION, staff.staffToken("ANALYST"))
			.contentType("application/json").content("""
					{"slug":"by-analyst","nameEn":"By an analyst","nameAm":"ማህበረሰብ","centroid":{"lat":9.02,"lng":38.80}}"""))
			.andExpect(status().isForbidden());
	}

	@Test
	void theDaysHaveLimits() throws Exception {
		String bearer = new StaffTokens(db, tokens).staffToken("ANALYST");
		LocalDate now = LocalDate.now(TimeConfig.ADDIS_ABABA);
		read(bearer, "routes?from=" + now.minusDays(91)).andExpect(status().isOk())
			.andExpect(jsonPath("$.days.length()").value(92))
			.andExpect(jsonPath("$.total.peopleLooking").doesNotExist());
		read(bearer, "routes").andExpect(jsonPath("$.from").value(now.withDayOfMonth(1).toString()));
		read(bearer, "routes?from=" + now.minusDays(92)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("from"));
		read(bearer, "routes?to=" + now.plusDays(1)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("to"));
		read(bearer, "routes?from=" + now + "&to=" + now.minusDays(1)).andExpect(status().isBadRequest());
		read(bearer, "hours?date=" + now.plusDays(15)).andExpect(status().isBadRequest());
		read(bearer, "hours?date=" + now.plusDays(1)).andExpect(status().isOk());
	}

	private ResultActions read(String bearer, String path) throws Exception {
		return mvc.perform(get("/admin/v1/reports/" + path).header(HttpHeaders.AUTHORIZATION, bearer));
	}

}
