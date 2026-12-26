package com.condoride.api.demand.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import com.condoride.api.IntegrationTest;
import com.condoride.api.demand.QueryCount;
import com.condoride.api.demand.application.DemandFixtures.Passenger;
import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideEvents.RidePublished;
import com.condoride.api.ride.application.RideEvents.RideStarted;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.modulith.events.IncompleteEventPublications;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.ride.application.RideFixtures.addis;
import static com.condoride.api.ride.application.RideFixtures.body;
import static com.condoride.api.ride.application.RideFixtures.morning;
import static com.condoride.api.ride.application.RideFixtures.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** From a published ride to the message about it (technical design §9.6). Nothing here ever books a seat. */
@IntegrationTest
@Import(RecordingNotifier.class)
class RouteAlertTests {

	private static final int EVERY_DAY = 127;

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RecordingNotifier notifier;

	@Autowired
	RouteAlertDispatch dispatch;

	@Autowired
	RouteAlertMatching matching;

	@Autowired
	ApplicationEventPublisher publisher;

	@Autowired
	IncompleteEventPublications incomplete;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	QueryCount queries;

	private DemandFixtures demand;

	private Passenger hana;

	private Driver driver;

	@BeforeEach
	void setUp() {
		demand = new DemandFixtures(mvc, db, tokens);
		hana = demand.passenger();
		driver = demand.rides.driver();
	}

	// ------------------------------------------------------------------------------------------------ one ride

	@Test
	void aRideLeadsToOneMessageThatOpensIt() throws Exception {
		UUID alert = demand.saved(hana, demand.alert(1, 3, EVERY_DAY, "07:00", "08:00", "\"seats\":2"));
		UUID ride = published(morning(1), 3);
		assertThat(statuses(alert)).containsExactly("PENDING");
		dispatch.run();
		assertThat(notifier.to(hana.id())).as("the rest of a schedule may still come").isEmpty();

		tell(alert);
		Notice notice = notifier.to(hana.id()).getFirst();
		assertThat(notice.type()).isEqualTo(NoticeType.ROUTE_ALERT_MATCHED);
		Instant pickup = morning(1).plusSeconds(600);
		assertThat(notice.params()).isEqualTo(Map.of("from", new Name("Stop 1", "ፌርማታ 1"), "to",
				new Name("Stop 3", "ፌርማታ 3"), "at", new At(pickup), "count", new Count(1)));
		assertThat(notice.target().kind()).isEqualTo(TargetKind.RIDE);
		assertThat(notice.target().id()).isEqualTo(ride);
		assertThat(notice.target().query()).isEqualTo(
				Map.of("pickup", demand.stop(1).toString(), "dropoff", demand.stop(3).toString(), "seats", "2"));
		assertThat(notice.dedupeKey()).startsWith("route-alert:");
		assertThat(notice.usefulUntil()).isEqualTo(pickup);
		assertThat(notice.urgentAt()).isEqualTo(pickup);

		tell(alert);
		assertThat(notifier.to(hana.id())).hasSize(1);
		assertThat(statuses(alert)).containsExactly("NOTIFIED");
		assertThat(db.fetch("SELECT 1 FROM booking.bookings WHERE ride_id = ?", ride)).isEmpty();
		assertThat(db.resultQuery("SELECT DISTINCT seats_reserved::int FROM ride.ride_segments WHERE ride_id = ?", ride)
			.fetch(0, Integer.class)).containsExactly(0);
	}

	@Test
	void theAlertDecidesWhichRidesSuit() throws Exception {
		LocalDate day = today().plusDays(1);
		int tomorrow = SavedRoute.bit(day);
		int dayAfter = SavedRoute.bit(day.plusDays(1));
		UUID exact = alert(0, 4, tomorrow, "07:00", "07:01", null);
		UUID atTheEnd = alert(0, 4, tomorrow, "06:00", "07:00", null);
		UUID tooEarly = alert(0, 4, tomorrow, "06:00", "06:59", null);
		UUID tooLate = alert(0, 4, tomorrow, "07:01", "08:00", null);
		UUID otherDay = alert(0, 4, EVERY_DAY - tomorrow, "07:00", "08:00", null);
		UUID opposite = alert(4, 0, tomorrow, "07:00", "08:00", null);
		UUID tooMany = alert(0, 4, tomorrow, "07:00", "08:00", "\"seats\":4");
		UUID off = alert(0, 4, tomorrow, "07:00", "08:00", "\"alertsEnabled\":false");
		published(morning(1), 3);
		assertThat(List.of(exact, atTheEnd)).allSatisfy(id -> assertThat(statuses(id)).containsExactly("PENDING"));
		assertThat(List.of(tooEarly, tooLate, otherDay, opposite, tooMany, off))
			.allSatisfy(id -> assertThat(statuses(id)).isEmpty());

		UUID lastMinute = alert(0, 4, tomorrow, "23:00", "23:59", null);
		UUID midnight = alert(0, 4, dayAfter, "00:00", "00:30", null);
		UUID midnightBefore = alert(0, 4, tomorrow, "00:00", "00:30", null);
		published(addis(day, "23:59"), 3);
		assertThat(statuses(lastMinute)).hasSize(1);
		assertThat(statuses(midnight)).isEmpty();
		published(addis(day.plusDays(1), "00:00"), 3);
		assertThat(statuses(lastMinute)).hasSize(1);
		assertThat(statuses(midnight)).hasSize(1);
		assertThat(statuses(midnightBefore)).isEmpty();
	}

	@Test
	void theWalkOfTheAlertCounts() throws Exception {
		UUID home = demand.placeNear(1, 200);
		UUID near = demand.saved(demand.passenger(),
				DemandFixtures.alert(home, demand.stop(4), EVERY_DAY, "07:00", "08:00", "\"maxWalkMeters\":400"));
		UUID far = demand.saved(demand.passenger(),
				DemandFixtures.alert(home, demand.stop(4), EVERY_DAY, "07:00", "08:00", "\"maxWalkMeters\":100"));
		published(morning(1), 3);
		assertThat(statuses(near)).containsExactly("PENDING");
		assertThat(statuses(far)).isEmpty();
		UUID passenger = tell(near);
		Notice notice = notifier.to(passenger).getFirst();
		assertThat(notice.target().query()).containsEntry("pickup", demand.stop(1).toString());
		assertThat(notice.params()).containsEntry("from", new Name("Stop 9", "ፌርማታ 9"));
	}

	@Test
	void onlyTheComingTwoWeeksCount() throws Exception {
		UUID alert = alert(0, 4, EVERY_DAY, "00:00", "23:59", null);
		published(addis(today().plusDays(15), "00:00"), 3);
		assertThat(statuses(alert)).isEmpty();
		published(addis(today().plusDays(14), "23:00"), 3);
		assertThat(statuses(alert)).hasSize(1);
	}

	// ------------------------------------------------------------------------------------------------ schedules

	@Test
	void aNewScheduleIsOneMessageAndItsLaterRidesNone() throws Exception {
		UUID alert = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		int first = today().plusDays(1).getDayOfWeek().getValue();
		int second = today().plusDays(2).getDayOfWeek().getValue();
		String schedule = JsonPath.read(body(demand.rides.as(driver, post("/v1/driver/recurring-schedules"), """
				{"vehicleId":"%s","routeVersionId":"%s","daysOfWeek":[%d,%d],"departureTime":"07:00","seatsOffered":3,\
				"paymentMethods":["CASH"],"validFrom":"%s"}""".formatted(driver.vehicle(), demand.route.versionId(),
				first, second, today().plusDays(1))).andExpect(status().isCreated())), "$.schedule.id");
		settled();
		assertThat(statuses(alert)).hasSize(4).containsOnly("PENDING");
		tell(alert);
		assertThat(notifier.to(hana.id())).hasSize(1);
		Notice notice = notifier.to(hana.id()).getFirst();
		assertThat(notice.params()).containsEntry("count", new Count(4)).containsEntry("at", new At(morning(1)));
		assertThat(notice.target().kind()).isEqualTo(TargetKind.SAVED_ROUTE);
		assertThat(notice.target().id()).isEqualTo(alert);
		assertThat(notice.target().query()).isEqualTo(Map.of("day", today().plusDays(1).toString()));
		assertThat(notice.usefulUntil()).isEqualTo(morning(9));
		assertThat(notice.urgentAt()).isEqualTo(morning(1));

		// More of its rides appear, as every hour; and one of another driver.
		int third = today().plusDays(3).getDayOfWeek().getValue();
		demand.rides.as(driver, patch("/v1/driver/recurring-schedules/" + schedule),
				"{\"daysOfWeek\":[%d,%d,%d]}".formatted(first, second, third)).andExpect(status().isOk());
		settled();
		assertThat(statuses(alert)).contains("PENDING");
		tell(alert);
		assertThat(notifier.to(hana.id())).hasSize(1);
		assertThat(statuses(alert)).containsOnly("NOTIFIED", "SKIPPED");
		published(morning(1), 3);
		tell(alert);
		assertThat(notifier.to(hana.id())).hasSize(2);
		assertThat(notifier.to(hana.id()).getLast().target().kind()).isEqualTo(TargetKind.RIDE);
	}

	// ------------------------------------------------------------------------------------------------ changes in between

	@Test
	void aRideThatIsGoneBeforeTheMessageIsNotTold() throws Exception {
		UUID alert = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		UUID ride = published(morning(1), 3);
		demand.rides.as(driver, post("/v1/driver/rides/" + ride + "/cancel"), "{\"reason\":\"The car broke down\"}")
			.andExpect(status().isOk());
		tell(alert);
		assertThat(notifier.to(hana.id())).isEmpty();
		assertThat(statuses(alert)).containsExactly("SKIPPED");

		UUID again = demand.published(driver, morning(1), 3);
		settled();
		tell(alert);
		assertThat(notifier.to(hana.id())).singleElement()
			.satisfies(notice -> assertThat(notice.target().id()).isEqualTo(again));
	}

	@Test
	void theAlertIsAskedAgainBeforeTheMessage() throws Exception {
		UUID off = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		UUID changed = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:01", null));
		UUID deleted = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:02", null));
		published(morning(1), 3);
		change(off, "{\"alertsEnabled\":false}");
		change(changed, "{\"windowStart\":\"07:30\"}");
		demand.send(hana, delete("/v1/me/saved-routes/" + deleted), "").andExpect(status().isNoContent());
		assertThat(statuses(deleted)).isEmpty();
		tell(off);
		tell(changed);
		assertThat(notifier.to(hana.id())).isEmpty();
		assertThat(statuses(off)).containsExactly("SKIPPED");
		assertThat(statuses(changed)).containsExactly("SKIPPED");
		// Once told, an alert can be deleted too.
		change(off, "{\"alertsEnabled\":true}");
		published(morning(1).plusSeconds(60), 3);
		tell(off);
		assertThat(notifier.to(hana.id())).hasSize(1);
		demand.send(hana, delete("/v1/me/saved-routes/" + off), "").andExpect(status().isNoContent());
	}

	// ------------------------------------------------------------------------------------------------ seats

	@Test
	void aSeatThatIsFreeAgainIsWorthAMessage() throws Exception {
		UUID early = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		UUID ride = published(morning(1), 1);
		Passenger abebe = demand.passenger();
		UUID booking = demand.booked(abebe, ride, 1, 3, 1);
		tell(early);
		assertThat(notifier.to(hana.id())).as("full by now").isEmpty();
		assertThat(statuses(early)).containsExactly("SKIPPED");
		Passenger sara = demand.passenger();
		UUID late = demand.saved(sara, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		// Whoever gives up the seat wants no message about it.
		UUID own = demand.saved(abebe, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));

		demand.cancelled(abebe, booking);
		settled();
		assertThat(statuses(own)).isEmpty();
		tell(early);
		tell(late);
		assertThat(notifier.to(hana.id())).hasSize(1);
		assertThat(notifier.to(sara.id())).hasSize(1);

		// And once told, not again.
		demand.cancelled(abebe, demand.booked(abebe, ride, 0, 4, 1));
		settled();
		assertThat(statuses(early)).containsExactly("NOTIFIED");
		tell(early);
		assertThat(notifier.to(hana.id())).hasSize(1);
	}

	@Test
	void nobodyHearsOfARideTheyDriveOrCannotTake() throws Exception {
		Passenger himself = new Passenger(driver.id(), driver.bearer());
		UUID own = demand.saved(himself, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		UUID travelling = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		UUID first = published(morning(1), 3);
		demand.booked(hana, first, 0, 4, 1);
		tell(travelling);
		assertThat(notifier.to(hana.id())).as("booked before the message").isEmpty();
		demand.published(demand.rides.driver(), morning(1).plusSeconds(1200), 3);
		settled();
		assertThat(statuses(travelling)).as("on the way at that time").containsExactly("SKIPPED");
		assertThat(statuses(own)).as("another driver's ride").hasSize(1);
		demand.published(demand.rides.driver(), morning(1).plusSeconds(RideFixtures.DURATION_S), 3);
		settled();
		assertThat(statuses(travelling)).as("just after it").containsExactlyInAnyOrder("SKIPPED", "PENDING");
	}

	@Test
	void aRideThatHasStartedCountsWithItsEstimates() throws Exception {
		Instant soon = Instant.now().plus(Duration.ofHours(1));
		UUID ride = published(soon, 3);
		demand.leave(ride);
		UUID onItsWay = alert(1, 4, EVERY_DAY, "00:00", "23:59", null);
		UUID passed = alert(0, 4, EVERY_DAY, "00:00", "23:59", null);
		started(ride, false);
		assertThat(statuses(onItsWay)).isEmpty();
		started(ride, true);
		assertThat(statuses(passed)).isEmpty();
		assertThat(statuses(onItsWay)).containsExactly("PENDING");
		Notice notice = notifier.to(tell(onItsWay)).getFirst();
		assertThat(((At) notice.params().get("at")).value()).isBetween(Instant.now().plusSeconds(400),
				Instant.now().plusSeconds(800));
	}

	// ------------------------------------------------------------------------------------------------ delivery

	@Test
	void anEventThatComesTwiceChangesNothing() throws Exception {
		UUID alert = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		UUID ride = published(morning(1), 3);
		RidePublished event = new RidePublished(UUID.randomUUID(), ride, driver.id(), demand.route.versionId(), morning(1),
				null, Instant.now());
		for (int i = 0; i < 2; i++) {
			tx.executeWithoutResult(status -> publisher.publishEvent(event));
			settled();
		}
		// Two that concern the same ride at the same moment.
		tx.executeWithoutResult(status -> {
			for (int i = 0; i < 2; i++) {
				publisher.publishEvent(new RideStarted(UUID.randomUUID(), ride, driver.id(), demand.route.versionId(), true,
						Instant.now()));
			}
		});
		settled();
		assertThat(statuses(alert)).containsExactly("PENDING");
		tell(alert);
		tx.executeWithoutResult(status -> publisher.publishEvent(event));
		settled();
		tell(alert);
		assertThat(notifier.to(hana.id())).hasSize(1);
	}

	@Test
	void aMessageThatFailsHoldsUpNoOther() throws Exception {
		Passenger sara = demand.passenger();
		UUID failing = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		UUID fine = demand.saved(sara, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		published(morning(1), 3);
		notifier.failFor(hana.id(), true);
		age(failing);
		age(fine);
		dispatch.run();
		assertThat(notifier.to(sara.id())).hasSize(1);
		assertThat(statuses(failing)).containsExactly("PENDING");
		notifier.failFor(hana.id(), false);
		dispatch.run();
		assertThat(notifier.to(hana.id())).hasSize(1);
	}

	@Test
	void publishingDoesNotWaitForTheAlerts() throws Exception {
		UUID alert = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CompletableFuture<Void> lock = CompletableFuture.runAsync(() -> tx.executeWithoutResult(status -> {
			db.execute("LOCK TABLE passenger.saved_routes IN ACCESS EXCLUSIVE MODE");
			locked.countDown();
			try {
				release.await();
			}
			catch (InterruptedException ex) {
				throw new IllegalStateException(ex);
			}
		}));
		try {
			locked.await();
			assertThat(CompletableFuture.supplyAsync(() -> {
				try {
					return demand.published(driver, morning(1), 3);
				}
				catch (Exception ex) {
					throw new IllegalStateException(ex);
				}
			})).succeedsWithin(Duration.ofSeconds(20));
		}
		finally {
			release.countDown();
		}
		lock.join();
		settled();
		assertThat(statuses(alert)).containsExactly("PENDING");
	}

	@Test
	void aFailureBreaksNoPublishingAndIsTriedAgain() throws Exception {
		UUID alert = demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		db.execute("ALTER TABLE demand.route_alert_matches ADD CONSTRAINT broken CHECK (false) NOT VALID");
		UUID ride;
		try {
			ride = demand.published(driver, morning(1), 3);
			Thread.sleep(1500);
			assertThat(waiting()).isPositive();
		}
		finally {
			db.execute("ALTER TABLE demand.route_alert_matches DROP CONSTRAINT broken");
		}
		assertThat(statuses(alert)).isEmpty();
		incomplete.resubmitIncompletePublications(
				publication -> publication.getEvent() instanceof RidePublished event && event.rideId().equals(ride));
		settled();
		assertThat(statuses(alert)).containsExactly("PENDING");
	}

	@Test
	void thousandsOfAlertsTakeFewStatementsAndTwoInstancesTellEachOnce() throws Exception {
		UUID ride = demand.published(driver, morning(1), 3);
		settled();
		demand.saved(hana, demand.alert(0, 4, EVERY_DAY, "07:00", "08:00", null));
		int one = look(ride);
		db.execute("DELETE FROM demand.route_alert_matches WHERE ride_id = ?", ride);
		int count = RouteAlertMatching.PAGE + 100;
		db.execute("WITH people AS (INSERT INTO identity.users (id, phone_e164) SELECT gen_random_uuid(), "
				+ "'+25170' || lpad(n::text, 7, '0') FROM generate_series(1, ?) n RETURNING id) "
				+ "INSERT INTO passenger.saved_routes (id, user_id, origin_place_id, destination_place_id, days_of_week, "
				+ "window_start, window_end, max_walk_m) SELECT gen_random_uuid(), id, ?, ?, 127, '07:00', '08:00', 500 "
				+ "FROM people", count, demand.stop(0), demand.stop(4));
		int many = look(ride);
		assertThat(many).as("two pages instead of one").isLessThanOrEqualTo(2 * one);
		assertThat(byStatus(ride)).isEqualTo(Map.of("PENDING", (long) count + 1));

		db.execute("UPDATE demand.route_alert_matches SET matched_at = matched_at - interval '1 minute' WHERE ride_id = ?",
				ride);
		RideFixtures.together(Collections.nCopies(2, () -> {
			dispatch.run();
			return null;
		}));
		assertThat(byStatus(ride)).isEqualTo(Map.of("NOTIFIED", (long) count + 1));
		List<UUID> told = db.resultQuery("SELECT passenger_user_id FROM demand.route_alert_matches WHERE ride_id = ?", ride)
			.fetch(0, UUID.class);
		assertThat(told).hasSize(count + 1).allSatisfy(id -> assertThat(notifier.to(id)).hasSize(1));
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private UUID alert(int from, int to, int days, String start, String end, String more) throws Exception {
		return demand.saved(demand.passenger(), demand.alert(from, to, days, start, end, more));
	}

	private void change(UUID alert, String json) throws Exception {
		demand.send(hana, patch("/v1/me/saved-routes/" + alert), json).andExpect(status().isOk());
	}

	/** By {@link #driver} or, when that one is on the road at the time, by another; the alerts have been looked at. */
	private UUID published(Instant departure, int seats) throws Exception {
		Driver by = db.fetch("SELECT 1 FROM ride.rides WHERE driver_id = ?", driver.id()).isEmpty() ? driver
				: demand.rides.driver();
		UUID ride = demand.published(by, departure, seats);
		settled();
		return ride;
	}

	/** As when its driver sets off; the ride itself has left already ({@link DemandFixtures#leave}). */
	private void started(UUID ride, boolean enRouteBooking) throws Exception {
		tx.executeWithoutResult(status -> publisher.publishEvent(new RideStarted(UUID.randomUUID(), ride, driver.id(),
				demand.route.versionId(), enRouteBooking, Instant.now())));
		settled();
	}

	private int look(UUID ride) throws Exception {
		return queries.of(() -> tx.executeWithoutResult(status -> matching.match(ride)));
	}

	/** Until no event waits for the route alerts. */
	private void settled() throws Exception {
		for (int i = 0; i < 400 && waiting() > 0; i++) {
			Thread.sleep(25);
		}
		assertThat(waiting()).isZero();
	}

	private int waiting() {
		return db.resultQuery("SELECT count(*)::int FROM platform.event_publication WHERE completion_date IS NULL "
				+ "AND listener_id LIKE '%RouteAlertListener%'").fetchOne(0, Integer.class);
	}

	/** Its matches have waited long enough: the next round is about them. Returns the passenger. */
	private UUID tell(UUID alert) {
		age(alert);
		dispatch.run();
		return db.resultQuery("SELECT user_id FROM passenger.saved_routes WHERE id = ?", alert).fetchOne(0, UUID.class);
	}

	private void age(UUID alert) {
		db.execute("UPDATE demand.route_alert_matches SET matched_at = matched_at - interval '1 minute' "
				+ "WHERE saved_route_id = ?", alert);
	}

	private List<String> statuses(UUID alert) {
		return db.resultQuery("SELECT status FROM demand.route_alert_matches WHERE saved_route_id = ? ORDER BY departure_at",
				alert).fetch(0, String.class);
	}

	private Map<String, Long> byStatus(UUID ride) {
		return db.resultQuery("SELECT status, count(*) FROM demand.route_alert_matches WHERE ride_id = ? GROUP BY status",
				ride).fetchMap(row -> row.get(0, String.class), row -> row.get(1, Long.class));
	}

}
