package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import com.condoride.api.IntegrationTest;
import com.condoride.api.driver.application.DriverEvents.DriverStatusChanged;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.payment.application.CashPayment;
import com.condoride.api.payment.application.OnlinePayment;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.money.Money;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.ride.application.RideCommands.NewSchedule;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.ride.application.RideViews.NextRide;
import com.condoride.api.ride.application.RideViews.Schedule;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.ScheduleStore;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.ride.application.RideFixtures.addis;
import static com.condoride.api.ride.application.RideFixtures.body;
import static com.condoride.api.ride.application.RideFixtures.location;
import static com.condoride.api.ride.application.RideFixtures.locations;
import static com.condoride.api.ride.application.RideFixtures.today;
import static com.condoride.api.ride.application.RideFixtures.with;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Recurring schedules and the generation of their rides (product requirements §11.1, AC-08). */
@IntegrationTest
class RecurringScheduleTests {

	private static final String EVERY_DAY = "[1,2,3,4,5,6,7]";

	/** Rides of an every-day schedule from tomorrow on: {@code condoride.ride.generation-days}. */
	private static final int DAYS = 14;

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	ScheduleGenerator generator;

	@Autowired
	PublishEligibility eligibility;

	@Autowired
	RouteCatalog routes;

	@Autowired
	Vehicles vehicles;

	@Autowired
	Fares fares;

	@Autowired
	RideStore rides;

	@Autowired
	ScheduleStore schedules;

	@Autowired
	RideHistory history;

	@Autowired
	RideProperties properties;

	@Autowired
	RideRules rideRules;

	@Autowired
	RideRunProperties run;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	ApplicationEventPublisher publisher;

	@Autowired
	OnlinePayment onlinePayment;

	@Autowired
	CashPayment cashPayment;

	@Autowired
	Scheduler scheduler;

	private RideFixtures fixtures;

	private Driver driver;

	private Route route;

	@BeforeEach
	void setUp() {
		fixtures = new RideFixtures(mvc, db, tokens);
		driver = fixtures.driver();
		route = fixtures.route();
	}

	// ------------------------------------------------------------------------------------------------ create

	@Test
	void aNewSchedulePublishesTheComingDaysAtOnce() throws Exception {
		String created = body(create(with(tomorrowOn(EVERY_DAY), "\"blockPickupEnabled\":true")).andExpect(status().isCreated())
			.andExpect(jsonPath("$.schedule.status").value("ACTIVE"))
			.andExpect(jsonPath("$.schedule.blockPickupEnabled").value(true))
			.andExpect(jsonPath("$.schedule.route.id").value(route.id().toString()))
			.andExpect(jsonPath("$.schedule.vehicle.id").value(driver.vehicle().toString()))
			.andExpect(jsonPath("$.schedule.daysOfWeek", Matchers.contains(1, 2, 3, 4, 5, 6, 7)))
			.andExpect(jsonPath("$.schedule.departureTime").value("07:00"))
			.andExpect(jsonPath("$.schedule.bookingCutoffMinutes").value(10))
			.andExpect(jsonPath("$.schedule.nextRides.length()").value(DAYS))
			.andExpect(jsonPath("$.schedule.nextRides[0].departureAt").value(RideFixtures.morning(1).toString()))
			.andExpect(jsonPath("$.schedule.lastSkipReason").doesNotExist())
			.andExpect(jsonPath("$.returnSchedule").doesNotExist()));
		String id = JsonPath.read(created, "$.schedule.id");
		String ride = JsonPath.read(created, "$.schedule.nextRides[2].rideId");
		fixtures.as(driver, get("/v1/driver/rides/" + ride), "")
			.andExpect(jsonPath("$.scheduleId").value(id))
			.andExpect(jsonPath("$.blockPickupEnabled").value(true))
			.andExpect(jsonPath("$.occurrenceDate").value(today().plusDays(3).toString()))
			.andExpect(jsonPath("$.departureAt").value(RideFixtures.morning(3).toString()))
			.andExpect(jsonPath("$.segments.length()").value(4));
		assertThat(db.fetchValue("SELECT actor_type FROM ride.ride_status_history WHERE ride_id = ?::uuid", ride))
			.isEqualTo("SYSTEM");
	}

	@Test
	void aReturnTripIsLinkedButIndependent() throws Exception {
		Route back = fixtures.route();
		String created = body(create(with(tomorrowOn(EVERY_DAY),
				"\"returnTrip\":{\"routeVersionId\":\"" + back.versionId() + "\",\"departureTime\":\"17:30\"}"))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.returnSchedule.departureTime").value("17:30"))
			.andExpect(jsonPath("$.returnSchedule.route.id").value(back.id().toString()))
			.andExpect(jsonPath("$.returnSchedule.nextRides.length()").value(DAYS)));
		String outbound = JsonPath.read(created, "$.schedule.id");
		String returning = JsonPath.read(created, "$.returnSchedule.id");
		assertThat(JsonPath.<String>read(created, "$.schedule.pairedScheduleId")).isEqualTo(returning);
		assertThat(JsonPath.<String>read(created, "$.returnSchedule.pairedScheduleId")).isEqualTo(outbound);

		change(outbound, "{\"status\":\"ENDED\"}").andExpect(status().isOk());
		fixtures.as(driver, get("/v1/driver/recurring-schedules"), "")
			.andExpect(jsonPath("$[*].id", Matchers.containsInAnyOrder(outbound, returning)));
		fixtures.as(driver, get("/v1/driver/recurring-schedules/" + returning), "")
			.andExpect(jsonPath("$.status").value("ACTIVE"));
	}

	@Test
	void aScheduleFollowsThePublishRules() throws Exception {
		refused(tomorrowOn(EVERY_DAY).replace("\"seatsOffered\":3", "\"seatsOffered\":5"), 422, "SEATS_EXCEED_CAPACITY");
		refused(tomorrowOn(EVERY_DAY).replace("CASH", "GATEWAY"), 400, "VALIDATION_FAILED");
		refused(tomorrowOn("[]"), 400, "VALIDATION_FAILED");
		refused(tomorrowOn("[8]"), 400, "VALIDATION_FAILED");
		refused(tomorrowOn(EVERY_DAY).replace("07:00", "7:00"), 400, "VALIDATION_FAILED");
		refused(tomorrowOn(EVERY_DAY).replace("07:00", "24:00"), 400, "VALIDATION_FAILED");
		refused(tomorrowOn(EVERY_DAY).replace(today().plusDays(1).toString(), today().minusDays(1).toString()), 400,
				"VALIDATION_FAILED");
		refused(with(tomorrowOn(EVERY_DAY), "\"validUntil\":\"" + today() + "\""), 400, "VALIDATION_FAILED");
		refused(tomorrowOn(EVERY_DAY).replace(route.versionId().toString(), UUID.randomUUID().toString()), 409,
				"ROUTE_INCOMPATIBLE");
		refused(tomorrowOn(EVERY_DAY).replace(driver.vehicle().toString(), UUID.randomUUID().toString()), 403,
				"DRIVER_NOT_ELIGIBLE");
		refused(with(tomorrowOn(EVERY_DAY), locations(location(route.places().get(4), true, false, true))), 422,
				"COLLECTION_LOCATION_INVALID");
		// Monday only, but the schedule also runs on Tuesday.
		fixtures.serviceWindow(route, 1, "06:00", "09:00");
		refused(tomorrowOn("[1,2]"), 409, "ROUTE_INCOMPATIBLE");
		create(tomorrowOn("[1]")).andExpect(status().isCreated());
		assertThat(schedules.ofDriver(driver.id())).hasSize(1);
	}

	// ------------------------------------------------------------------------------------------------ generation

	@Test
	void generatingAgainOrAtTheSameTimeAddsNothing() throws Exception {
		// Alerts that other tests left behind would point at the rides that are deleted here.
		db.execute("UPDATE passenger.saved_routes SET alerts_enabled = false");
		UUID id = created(tomorrowOn(EVERY_DAY));
		assertThat(generator.generate(id)).isZero();
		new StoredMessages(db).awaitListeners();
		db.execute("DELETE FROM ride.ride_status_history WHERE ride_id IN (SELECT id FROM ride.rides WHERE schedule_id = ?)", id);
		for (String table : List.of("ride_segments", "ride_stops", "ride_service_locations")) {
			db.execute("DELETE FROM ride." + table + " WHERE ride_id IN (SELECT id FROM ride.rides WHERE schedule_id = ?)", id);
		}
		db.execute("DELETE FROM ride.rides WHERE schedule_id = ?", id);

		List<Integer> published = RideFixtures
			.together(IntStream.range(0, 6).<java.util.concurrent.Callable<Integer>>mapToObj(i -> () -> generator.generate(id))
				.toList());
		assertThat(published.stream().mapToInt(Integer::intValue).sum()).isEqualTo(DAYS);
		assertThat(occurrences(id)).hasSize(DAYS).doesNotHaveDuplicates();
		// Losing the race is not a skipped day.
		assertThat(schedule(id).getLastSkipReason()).isNull();
	}

	@Test
	void aCancelledDayStaysCancelled() throws Exception {
		UUID id = created(tomorrowOn(EVERY_DAY));
		UUID ride = db.resultQuery("SELECT id FROM ride.rides WHERE schedule_id = ? AND occurrence_date = ?::date", id,
				today().plusDays(2).toString()).fetchOne(0, UUID.class);
		fixtures.as(driver, post("/v1/driver/rides/" + ride + "/cancel"), "{\"reason\":\"Holiday\"}")
			.andExpect(status().isOk());
		assertThat(generator.generate(id)).isZero();
		fixtures.as(driver, get("/v1/driver/recurring-schedules/" + id), "")
			.andExpect(jsonPath("$.nextRides.length()").value(DAYS))
			.andExpect(jsonPath("$.nextRides[1].status").value("CANCELLED"))
			.andExpect(jsonPath("$.nextRides[2].status").value("PUBLISHED"));
	}

	@Test
	void aDayThatConflictsIsSkippedAndTriedAgain() throws Exception {
		String manual = JsonPath.read(body(fixtures.as(driver, post("/v1/driver/rides"),
				RideFixtures.ride(driver, route, RideFixtures.morning(3), 3))), "$.id");
		UUID id = created(tomorrowOn(EVERY_DAY));
		assertThat(occurrences(id)).hasSize(DAYS - 1).doesNotContain(today().plusDays(3));
		assertThat(schedule(id).getLastSkipReason()).isEqualTo("JOURNEY_CONFLICT");

		fixtures.as(driver, post("/v1/driver/rides/" + manual + "/cancel"), "{\"reason\":\"Use the schedule\"}");
		assertThat(generator.generate(id)).isEqualTo(1);
		assertThat(occurrences(id)).contains(today().plusDays(3));
		assertThat(schedule(id).getLastSkipReason()).isNull();
	}

	@Test
	void daysAfterADocumentExpiresAreSkipped() throws Exception {
		fixtures.setExpiry(driver.id(), "DRIVING_LICENCE", today().plusDays(4));
		UUID id = created(tomorrowOn(EVERY_DAY));
		assertThat(occurrences(id)).containsExactly(today().plusDays(1), today().plusDays(2), today().plusDays(3),
				today().plusDays(4));
		assertThat(schedule(id).getLastSkipReason()).isEqualTo("DRIVER_NOT_ELIGIBLE");
	}

	@Test
	void anUnexpectedErrorOnOneDayDoesNotStopTheOthers() throws Exception {
		UUID id = At.paused(this);
		Instant broken = RideFixtures.morning(3);
		Fares failing = new Fares() {
			@Override
			public Price price(Section section, int seats) {
				if (section.pickupAt().equals(broken)) {
					throw new IllegalStateException("a bug");
				}
				return fares.price(section, seats);
			}

			@Override
			public List<Price> priceAll(List<Section> sections, int seats) {
				return fares.priceAll(sections, seats);
			}

			@Override
			public List<java.util.Optional<Price>> priceAvailable(List<Section> sections, int seats) {
				return fares.priceAvailable(sections, seats);
			}

			@Override
			public Quote quote(UUID passengerId, UUID rideId, Section section, int seats, Money pickupSurcharge) {
				return fares.quote(passengerId, rideId, section, seats, pickupSurcharge);
			}

			@Override
			public java.util.Optional<Quote> findQuote(UUID quoteId) {
				return fares.findQuote(quoteId);
			}
		};
		db.execute("UPDATE ride.recurring_schedules SET status = 'ACTIVE' WHERE id = ?", id);
		assertThat(new At(this, Clock.systemUTC(), failing).generator.generate(id)).isEqualTo(DAYS - 1);
		assertThat(occurrences(id)).hasSize(DAYS - 1).doesNotContain(today().plusDays(3));
		assertThat(schedule(id).getLastSkipReason()).isEqualTo("INTERNAL_ERROR");
	}

	@Test
	void theHourlyRoundGoesOnPastAScheduleThatCannotPublish() throws Exception {
		UUID blocked = At.paused(this);
		db.execute("UPDATE fleet.vehicles SET status = 'SUSPENDED', suspension_reason = 'x' WHERE id = ?", driver.vehicle());
		driver = fixtures.driver();
		UUID good = At.paused(this);
		db.execute("UPDATE ride.recurring_schedules SET status = 'ACTIVE' WHERE id IN (?, ?)", blocked, good);
		generator.run();
		assertThat(occurrences(blocked)).isEmpty();
		assertThat(schedule(blocked).getLastSkipReason()).isEqualTo("DRIVER_NOT_ELIGIBLE");
		assertThat(occurrences(good)).hasSize(DAYS);
		assertThat(scheduler.checkExists(JobKey.jobKey("schedule-generation", "ride"))).isTrue();
	}

	@Test
	void aNewRouteVersionIsUsedWhileTheChosenPlacesAreOnIt() throws Exception {
		List<UUID> p = route.places();
		String chosen = locations(location(p.get(0), true, false, true), location(p.get(4), false, true, false));
		UUID withChoice = At.paused(this, chosen);
		driver = fixtures.driver();
		UUID withoutChoice = At.paused(this);
		activate(withChoice, withoutChoice);

		// Version 2 drops a stop neither schedule named.
		UUID second = fixtures.version(route.id(), 2, List.of(p.get(0), p.get(1), p.get(3), p.get(4)));
		assertThat(generator.generate(withChoice)).isEqualTo(DAYS);
		assertThat(versionsUsed(withChoice)).containsExactly(second);

		// Version 3 ends somewhere else: the last stop the driver chose is gone.
		new StoredMessages(db).awaitListeners();
		db.execute("UPDATE ride.rides SET schedule_id = NULL, occurrence_date = NULL, status = 'CANCELLED', cancelled_at = now(), "
				+ "cancel_reason = 'x' WHERE schedule_id = ?", withChoice);
		UUID third = fixtures.version(route.id(), 3, List.of(p.get(0), p.get(1), fixtures.place(9)));
		assertThat(generator.generate(withChoice)).isZero();
		assertThat(schedule(withChoice).getLastSkipReason()).isEqualTo("ROUTE_INCOMPATIBLE");
		assertThat(generator.generate(withoutChoice)).isEqualTo(DAYS);
		assertThat(versionsUsed(withoutChoice)).containsExactly(third);

		db.execute("UPDATE geo.routes SET status = 'PAUSED' WHERE id = ?", route.id());
		assertThat(generator.generate(withChoice)).isZero();
		assertThat(schedule(withChoice).getLastSkipReason()).isEqualTo("ROUTE_INCOMPATIBLE");
	}

	// ------------------------------------------------------------------------------------------------ dates

	/** 21:30 UTC on Sunday 7 March 2027 is 00:30 on Monday in Addis Ababa. */
	@Test
	void daysAreCalendarDaysInAddisAbabaAroundMidnight() {
		At monday = new At(this, Instant.parse("2027-03-07T21:30:00Z"));

		Schedule early = monday.create(List.of(1), "00:45");
		assertThat(early.validFrom()).isEqualTo(LocalDate.of(2027, 3, 8));
		assertThat(early.nextRides()).extracting(NextRide::departureAt)
			.containsExactly(Instant.parse("2027-03-07T21:45:00Z"), Instant.parse("2027-03-14T21:45:00Z"),
					Instant.parse("2027-03-21T21:45:00Z"));
		assertThat(occurrences(early.id())).containsExactly(LocalDate.of(2027, 3, 8), LocalDate.of(2027, 3, 15),
				LocalDate.of(2027, 3, 22));

		// Monday 00:15 has just gone by: only the next two weeks, and not a skipped day.
		driver = fixtures.driver();
		Schedule missed = monday.create(List.of(1), "00:15");
		assertThat(occurrences(missed.id())).containsExactly(LocalDate.of(2027, 3, 15), LocalDate.of(2027, 3, 22));
		assertThat(missed.lastSkipReason()).isNull();

		// Sunday in UTC is over in Addis Ababa.
		driver = fixtures.driver();
		assertThat(occurrences(monday.create(List.of(7), "23:45").id())).containsExactly(LocalDate.of(2027, 3, 14),
				LocalDate.of(2027, 3, 21));

		// Half an hour earlier it is still Sunday there.
		driver = fixtures.driver();
		At sunday = new At(this, Instant.parse("2027-03-07T20:30:00Z"));
		Schedule late = sunday.create(List.of(7), "23:45");
		assertThat(late.validFrom()).isEqualTo(LocalDate.of(2027, 3, 7));
		assertThat(late.nextRides().getFirst().departureAt()).isEqualTo(Instant.parse("2027-03-07T20:45:00Z"));
	}

	@Test
	void theWindowMovesOnWithTheDays() {
		At first = new At(this, Instant.parse("2027-03-08T06:00:00Z"));
		UUID id = first.create(List.of(1, 3), "07:30").id();
		// Monday 8 March 07:30 was 04:30 UTC.
		assertThat(occurrences(id)).containsExactly(LocalDate.of(2027, 3, 10), LocalDate.of(2027, 3, 15),
				LocalDate.of(2027, 3, 17), LocalDate.of(2027, 3, 22));
		At later = new At(this, Instant.parse("2027-03-10T06:00:00Z"));
		assertThat(later.generator.generate(id)).isEqualTo(1);
		assertThat(occurrences(id)).contains(LocalDate.of(2027, 3, 24));
		assertThat(later.generator.generate(id)).isZero();
	}

	@Test
	void validityIsInclusive() throws Exception {
		LocalDate from = today().plusDays(2);
		UUID id = created(with(schedule(EVERY_DAY, from), "\"validUntil\":\"" + from.plusDays(1) + "\""));
		assertThat(occurrences(id)).containsExactly(from, from.plusDays(1));
	}

	// ------------------------------------------------------------------------------------------------ changes

	@Test
	void changesReachOnlyRidesThatDoNotExistYet() throws Exception {
		LocalDate from = today().plusDays(1);
		UUID id = created(with(schedule(EVERY_DAY, from), "\"validUntil\":\"" + from.plusDays(1) + "\""));
		change(id, "{\"departureTime\":\"08:15\",\"seatsOffered\":2,\"validUntil\":\"" + from.plusDays(2) + "\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.departureTime").value("08:15"))
			.andExpect(jsonPath("$.seatsOffered").value(2))
			.andExpect(jsonPath("$.nextRides[0].departureAt").value(addis(from, "07:00").toString()))
			.andExpect(jsonPath("$.nextRides[2].departureAt").value(addis(from.plusDays(2), "08:15").toString()))
			.andExpect(jsonPath("$.nextRides.length()").value(3));
		assertThat(db.resultQuery("SELECT seats_total FROM ride.rides WHERE schedule_id = ? ORDER BY departure_at", id)
			.fetch(0, Integer.class)).containsExactly(3, 3, 2);

		problem(change(id, "{\"seatsOffered\":5}"), 422, "SEATS_EXCEED_CAPACITY");
		problem(change(id, "{\"validUntil\":\"" + from.minusDays(1) + "\"}"), 400, "VALIDATION_FAILED");
		problem(change(id, "{\"daysOfWeek\":[]}"), 400, "VALIDATION_FAILED");
		fixtures.serviceWindow(route, 1, "06:00", "09:00");
		problem(change(id, "{\"daysOfWeek\":[1],\"departureTime\":\"09:30\"}"), 409, "ROUTE_INCOMPATIBLE");
	}

	@Test
	void pausingStopsGenerationAndEndingIsFinal() throws Exception {
		UUID id = At.paused(this);
		assertThat(generator.generate(id)).isZero();
		change(id, "{\"status\":\"ACTIVE\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.nextRides.length()").value(DAYS));
		change(id, "{\"status\":\"ENDED\"}").andExpect(status().isOk())
			// Rides that exist stay.
			.andExpect(jsonPath("$.nextRides[0].status").value("PUBLISHED"));
		problem(change(id, "{\"status\":\"ACTIVE\"}"), 409, "INVALID_STATE");
		problem(change(id, "{\"seatsOffered\":2}"), 409, "INVALID_STATE");
	}

	@Test
	void anotherDriversScheduleDoesNotExist() throws Exception {
		UUID id = created(tomorrowOn(EVERY_DAY));
		Driver other = fixtures.driver();
		problem(fixtures.as(other, get("/v1/driver/recurring-schedules/" + id), ""), 404, "NOT_FOUND");
		problem(fixtures.as(other, patch("/v1/driver/recurring-schedules/" + id), "{\"status\":\"ENDED\"}"), 404,
				"NOT_FOUND");
		fixtures.as(other, get("/v1/driver/recurring-schedules"), "").andExpect(jsonPath("$.length()").value(0));
		assertThat(schedule(id).getStatus()).isEqualTo("ACTIVE");
	}

	@Test
	void suspendingADriverPausesTheirSchedules() throws Exception {
		UUID id = created(tomorrowOn(EVERY_DAY));
		db.execute("UPDATE driver.driver_profiles SET verification_status = 'SUSPENDED', suspension_reason = 'x' "
				+ "WHERE user_id = ?", driver.id());
		tx.executeWithoutResult(status -> publisher.publishEvent(new DriverStatusChanged(UUID.randomUUID(), driver.id(),
				DriverStatus.APPROVED, DriverStatus.SUSPENDED, Instant.now())));
		RidePublishingTests.await(() -> "PAUSED".equals(schedule(id).getStatus()));
		assertThat(db.resultQuery("SELECT DISTINCT status FROM ride.rides WHERE schedule_id = ?", id).fetch(0, String.class))
			.containsExactly("CANCELLED");
		problem(change(id, "{\"status\":\"ACTIVE\"}"), 403, "DRIVER_NOT_ELIGIBLE");
		// The driver may still end it.
		change(id, "{\"status\":\"ENDED\"}").andExpect(status().isOk());
	}

	// ------------------------------------------------------------------------------------------------ helpers

	/** The ride services at a fixed time, or with other fares. */
	private static final class At {

		final RecurringSchedules schedules;

		final ScheduleGenerator generator;

		private final RecurringScheduleTests test;

		At(RecurringScheduleTests test, Instant now) {
			this(test, Clock.fixed(now, ZoneOffset.UTC), test.fares);
		}

		At(RecurringScheduleTests test, Clock clock, Fares fares) {
			this.test = test;
			PublishRules rules = new PublishRules(test.properties, test.rideRules, test.onlinePayment, test.cashPayment, clock);
			RidePublisher publisher = new RidePublisher(test.rides, new JourneyFares(fares), test.history,
					test.properties, clock);
			this.generator = new ScheduleGenerator(test.schedules, test.rides, test.eligibility, test.routes, rules,
					publisher, test.properties, test.tx, clock);
			this.schedules = new RecurringSchedules(test.eligibility, test.routes, test.vehicles, rules, generator,
					test.schedules, new DriverRideViews(test.rides, test.routes, test.vehicles, test.run,
							test.onlinePayment, test.cashPayment, clock), test.tx,
					test.publisher, clock);
		}

		Schedule create(List<Integer> days, String time) {
			return schedules.create(test.driver.id(),
					new NewSchedule(test.driver.vehicle(), test.route.versionId(), days, time, 3, null,
							List.of(PaymentMethod.CASH), null, null, null, null, null, null))
				.schedule();
		}

		/** A schedule from tomorrow on that has no rides yet. */
		static UUID paused(RecurringScheduleTests test, String... members) throws Exception {
			LocalDate later = today().plusDays(20);
			String request = test.schedule(EVERY_DAY, later);
			for (String member : members) {
				request = with(request, member);
			}
			UUID id = test.created(request);
			test.db.execute("UPDATE ride.recurring_schedules SET status = 'PAUSED', valid_from = ?::date WHERE id = ?",
					today().plusDays(1).toString(), id);
			return id;
		}

	}

	private void activate(UUID... ids) {
		for (UUID id : ids) {
			db.execute("UPDATE ride.recurring_schedules SET status = 'ACTIVE' WHERE id = ?", id);
		}
	}

	private String tomorrowOn(String days) {
		return schedule(days, today().plusDays(1));
	}

	private String schedule(String days, LocalDate validFrom) {
		return """
				{"vehicleId":"%s","routeVersionId":"%s","daysOfWeek":%s,"departureTime":"07:00","seatsOffered":3,\
				"paymentMethods":["CASH"],"validFrom":"%s"}""".formatted(driver.vehicle(), route.versionId(), days, validFrom);
	}

	private ResultActions create(String json) throws Exception {
		return fixtures.as(driver, post("/v1/driver/recurring-schedules"), json);
	}

	private UUID created(String json) throws Exception {
		return UUID.fromString(JsonPath.read(body(create(json).andExpect(status().isCreated())), "$.schedule.id"));
	}

	private void refused(String json, int httpStatus, String code) throws Exception {
		problem(create(json), httpStatus, code);
	}

	private static void problem(ResultActions result, int httpStatus, String code) throws Exception {
		result.andExpect(status().is(httpStatus)).andExpect(jsonPath("$.code").value(code));
	}

	private ResultActions change(Object id, String json) throws Exception {
		return fixtures.as(driver, patch("/v1/driver/recurring-schedules/" + id), json);
	}

	private com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord schedule(UUID id) {
		return schedules.find(id).orElseThrow();
	}

	private List<LocalDate> occurrences(UUID scheduleId) {
		return db.resultQuery("SELECT occurrence_date FROM ride.rides WHERE schedule_id = ? ORDER BY occurrence_date", scheduleId)
			.fetch(0, LocalDate.class);
	}

	private List<UUID> versionsUsed(UUID scheduleId) {
		return db.resultQuery("SELECT DISTINCT route_version_id FROM ride.rides WHERE schedule_id = ?", scheduleId)
			.fetch(0, UUID.class);
	}

}
