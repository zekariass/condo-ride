package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.BookingEvents.BookingDriverAccepted;
import com.condoride.api.booking.application.BookingEvents.BookingDriverRejected;
import com.condoride.api.booking.application.BookingEvents.BookingPendingDriverApproval;
import com.condoride.api.platform.realtime.Realtime.UserQueue;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RidePassengers;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.booking.application.BookingApi.await;
import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.OnTheWay.about;
import static com.condoride.api.booking.application.OnTheWay.event;
import static com.condoride.api.booking.application.OnTheWay.location;
import static com.condoride.api.booking.application.OnTheWay.stop;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Joining a ride on its way, always with the driver's acceptance (technical design §8.3), races included. */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class JoinRideTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideRunsStandIn runs;

	@Autowired
	RealtimeStandIn realtime;

	@Autowired
	BookingEventProbe events;

	@Autowired
	RidePassengers passengers;

	@Autowired
	HoldExpiry expiry;

	private BookingApi api;

	private OnTheWay way;

	private Passenger hana;

	/** 4 seats, 5 stops, on its way: stop 0 is behind it, stop 1 is 5 minutes away, the others 10 minutes each. */
	private Published ride;

	@BeforeEach
	void setUp() throws Exception {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, runs);
		hana = api.passenger();
		ride = way.underWay(4);
	}

	private String expireUnanswered() {
		expiry.run(BookingStatus.PENDING_DRIVER_APPROVAL);
		return "ran";
	}

	private void deadlinePassed(UUID bookingId) {
		db.execute("UPDATE booking.bookings SET driver_response_expires_at = now() - interval '1 second' WHERE id = ?",
				bookingId);
	}

	// ------------------------------------------------------------------------------------------------ asking

	@Test
	void joiningWaitsForTheDriver() throws Exception {
		Instant asked = Instant.now();
		UUID id = UUID.fromString(JsonPath.read(body(api.book(hana, api.quoted(hana, ride, 2, 4, 2))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PENDING_DRIVER_APPROVAL"))
			.andExpect(jsonPath("$.participationType").value("EN_ROUTE"))
			.andExpect(jsonPath("$.enRoute.stopsAway").value(2))
			.andExpect(jsonPath("$.enRoute.waitingTimeMinutes").value(14))
			.andExpect(jsonPath("$.cancellable").value(true))
			.andExpect(jsonPath("$.ride.vehicle.plate").doesNotExist())
			.andExpect(jsonPath("$.boarding").doesNotExist())), "$.id"));
		assertThat(api.seats(ride)).containsExactly(0, 0, 2, 2);
		String view = body(api.view(hana, id));
		assertThat(Instant.parse(JsonPath.read(view, "$.driverResponseExpiresAt"))).isBetween(asked.plusSeconds(119),
				Instant.now().plusSeconds(121));
		assertThat(JsonPath.<String>read(view, "$.enRoute.estimatedPickupAt")).isEqualTo(JsonPath.read(view, "$.pickup.at"));
		assertThat(passengers.mayFollow(ride.id(), hana.id())).isTrue();
		await(() -> events.of(BookingPendingDriverApproval.class, event -> event.bookingId().equals(id)).size() == 1);
		assertThat(realtime.to(ride.driverId(), UserQueue.EN_ROUTE_REQUESTS)).hasSize(1);

		Passenger second = api.passenger();
		UUID sooner = api.booked(second, ride, 1, 2, 1);
		String requests = body(way.requests(ride)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.serverTime").isNotEmpty())
			.andExpect(jsonPath("$.items.length()").value(2))
			.andExpect(jsonPath("$.items[0].bookingId").value(sooner.toString()))
			.andExpect(jsonPath("$.items[0].stopsAway").value(1))
			.andExpect(jsonPath("$.items[1].firstName").value("Hana"))
			.andExpect(jsonPath("$.items[1].seats").value(2))
			.andExpect(jsonPath("$.items[1].pickup.seq").value(2))
			.andExpect(jsonPath("$.items[1].dropoff.nameEn").value("Stop 4"))
			.andExpect(jsonPath("$.items[1].payable.amountMinor").value(way.payable(id)))
			.andExpect(jsonPath("$.items[1].paymentMethod").value("CASH")));
		assertThat(requests).doesNotContain("Bekele", "+251");
		way.manifest(ride).andExpect(jsonPath("$.passengers.length()").value(0));
	}

	/** Near the limit the driver has less than two minutes. */
	@Test
	void theDriverAnswersAMinuteBeforeTheVehicleIsThere() throws Exception {
		runs.at(ride.id(), 1, Duration.ofSeconds(182));
		UUID id = api.booked(hana, ride, 1, 4, 1);
		Instant pickup = db.resultQuery("SELECT pickup_at FROM booking.bookings WHERE id = ?", id).fetchOne(0, Instant.class);
		Instant deadline = db.resultQuery("SELECT driver_response_expires_at FROM booking.bookings WHERE id = ?", id)
			.fetchOne(0, Instant.class);
		assertThat(Duration.between(deadline, pickup)).isGreaterThanOrEqualTo(Duration.ofSeconds(60));
	}

	@Test
	void staffDecideHowJoiningWorks() throws Exception {
		RuleChanges rules = new RuleChanges(mvc, db, tokens);
		String quoteId = api.quoted(hana, ride, 1, 4, 1);
		Passenger waiting = api.passenger();
		UUID asked = api.booked(waiting, ride, 2, 4, 1);
		try {
			rules.change("joining", 1, Map.of("allowed", 0, "driverResponseSeconds", 120, "minPickupLeadSeconds", 180));
			refused(api.quote(api.passenger(), ride, 2, 4, 1), 409, "RIDE_NOT_BOOKABLE");
			refused(api.book(hana, quoteId), 409, "RIDE_NOT_BOOKABLE");
			// Who has already asked still gets an answer.
			way.accept(ride, asked).andExpect(status().isOk());

			rules.change("joining", 2, Map.of("allowed", 1, "driverResponseSeconds", 60, "minPickupLeadSeconds", 600));
			refused(api.book(hana, quoteId), 409, "PICKUP_NOT_REACHABLE");
			Instant before = Instant.now();
			UUID id = api.booked(hana, ride, 2, 4, 1);
			assertThat(db.resultQuery("SELECT driver_response_expires_at FROM booking.bookings WHERE id = ?", id)
				.fetchOne(0, Instant.class)).isBetween(before.plusSeconds(59), Instant.now().plusSeconds(61));
		}
		finally {
			RuleChanges.forget(db);
		}
	}

	@Test
	void whatCannotBeReachedCannotBeJoined() throws Exception {
		refused(api.quote(hana, ride, 0, 4, 1), 409, "PICKUP_NOT_REACHABLE");
		refused(api.quote(hana, ride, 3, 2, 1), 409, "INVALID_STOPS");
		refused(api.quote(OnTheWay.driver(ride), ride, 2, 4, 1), 409, "RIDE_NOT_BOOKABLE");
		String quoteId = api.quoted(hana, ride, 1, 4, 1);
		runs.at(ride.id(), 1, Duration.ofSeconds(170));
		refused(api.quote(hana, ride, 1, 4, 1), 409, "PICKUP_NOT_REACHABLE");
		refused(api.book(hana, quoteId), 409, "PICKUP_NOT_REACHABLE");
		runs.at(ride.id(), 1, Duration.ofMinutes(5));
		runs.silent(ride.id());
		refused(api.quote(hana, ride, 3, 4, 1), 409, "PICKUP_NOT_REACHABLE");
		refused(api.book(hana, quoteId), 409, "PICKUP_NOT_REACHABLE");
		runs.at(ride.id(), 1, Duration.ofMinutes(5));
		// The stop was marked as passed after the position was read: the stored mark decides.
		db.execute("UPDATE ride.ride_stops SET departed_at = now() WHERE ride_id = ? AND seq = 2", ride.id());
		refused(api.book(hana, quoteId), 409, "PICKUP_NOT_REACHABLE");
		db.execute("UPDATE ride.ride_stops SET departed_at = NULL WHERE ride_id = ? AND seq = 2", ride.id());
		api.restrict(ride.driverId());
		refused(api.book(hana, quoteId), 409, "CASH_NOT_AVAILABLE");
		db.execute("UPDATE ride.rides SET en_route_booking_enabled = false WHERE id = ?", ride.id());
		refused(api.quote(hana, ride, 2, 4, 1), 409, "RIDE_NOT_BOOKABLE");
		refused(api.book(hana, quoteId), 409, "RIDE_NOT_BOOKABLE");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void aRideThatHasNotStartedClosesAtItsCutoff() throws Exception {
		Published late = way.today(4);
		way.shouldHaveLeft(late, Duration.ofMinutes(5));
		runs.ready(late.id());
		runs.at(late.id(), 0, Duration.ofMinutes(5));
		refused(api.quote(hana, late, 1, 4, 1), 409, "BOOKING_CUTOFF_PASSED");
	}

	/** Quoted before the start, booked after it: it becomes a request, at the price that was shown. */
	@Test
	void aQuoteSurvivesTheStart() throws Exception {
		Published soon = way.today(4);
		String quoteId = api.quoted(hana, soon, 1, 4, 1);
		way.leave(soon);
		api.book(hana, quoteId)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PENDING_DRIVER_APPROVAL"));
	}

	@Test
	void theOverlapCheckUsesTheEstimates() throws Exception {
		// Stop 1 in 5 minutes, stop 3 in 25; the plan says 5 and 25 as well. Then it falls behind by an hour.
		runs.at(ride.id(), 1, Duration.ofMinutes(65));
		Published other = way.today(4);
		api.booked(hana, other, 0, 1, 1);
		refused(api.quote(hana, ride, 1, 3, 1), 409, "OVERLAPPING_BOOKING");
		runs.at(ride.id(), 1, Duration.ofMinutes(5));
		api.quote(hana, ride, 1, 3, 1).andExpect(status().isCreated());
	}

	@Test
	void thePriceIsThePlannedOneHoweverLateTheRideIs() throws Exception {
		String planned = body(api.quote(hana, ride, 1, 3, 1).andExpect(status().isCreated()));
		runs.at(ride.id(), 1, Duration.ofHours(3));
		String late = body(api.quote(hana, ride, 1, 3, 1).andExpect(status().isCreated()));
		assertThat(JsonPath.<Integer>read(late, "$.payable.amountMinor"))
			.isEqualTo(JsonPath.<Integer>read(planned, "$.payable.amountMinor"));
	}

	// ------------------------------------------------------------------------------------------------ answers

	@Test
	void anAcceptedPassengerIsBookedAndCanBoard() throws Exception {
		UUID id = api.booked(hana, ride, 1, 4, 2);
		way.accept(ride, id)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.bookingId").value(id.toString()))
			.andExpect(jsonPath("$.status").value("CONFIRMED"));
		String pin = JsonPath.read(body(api.view(hana, id)
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.participationType").value("EN_ROUTE"))
			.andExpect(jsonPath("$.ride.vehicle.plate").isNotEmpty())
			.andExpect(jsonPath("$.enRoute.stopsAway").value(1))
			.andExpect(jsonPath("$.driverResponseExpiresAt").doesNotExist())
			.andExpect(jsonPath("$.cancellable").value(false))), "$.boarding.pin");
		refused(api.preview(hana, id), 409, "INVALID_STATE");
		refused(way.accept(ride, id), 409, "INVALID_STATE");
		refused(way.reject(ride, id), 409, "INVALID_STATE");
		assertThat(api.seats(ride)).containsExactly(0, 2, 2, 2);
		assertThat(api.history(id)).containsExactly("null>PENDING_DRIVER_APPROVAL PASSENGER -",
				"PENDING_DRIVER_APPROVAL>CONFIRMED DRIVER -");
		await(() -> events.of(BookingDriverAccepted.class, event -> event.bookingId().equals(id)).size() == 1
				&& events.confirmed(id).size() == 1);
		way.requests(ride).andExpect(jsonPath("$.items.length()").value(0));
		way.manifest(ride).andExpect(jsonPath("$.passengers[0].participationType").value("EN_ROUTE"));
		assertThat(way.results(ride, event("ARRIVED_AT_STOP", stop(1)), OnTheWay.board(id, "PIN", pin)))
			.containsExactly("APPLIED", "APPLIED");
	}

	@Test
	void aDeclinedPassengerMayNotAskAgain() throws Exception {
		UUID id = api.booked(hana, ride, 1, 4, 2);
		String again = api.quoted(api.passenger(), ride, 1, 4, 1);
		way.reject(ride, id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		String view = body(api.view(hana, id)
			.andExpect(jsonPath("$.status").value("REJECTED"))
			.andExpect(jsonPath("$.ride.vehicle.plate").doesNotExist())
			.andExpect(jsonPath("$.enRoute").doesNotExist()));
		assertThat(view).doesNotContain("No room for bags");
		assertThat(api.history(id)).last().isEqualTo("PENDING_DRIVER_APPROVAL>REJECTED DRIVER No room for bags");
		refused(api.quote(hana, ride, 2, 4, 1), 409, "JOIN_REQUEST_CLOSED");
		await(() -> events.of(BookingDriverRejected.class, event -> event.bookingId().equals(id)).size() == 1);
		assertThat(again).isNotNull();
		assertThat(passengers.mayFollow(ride.id(), hana.id())).isFalse();
	}

	@Test
	void anUnansweredRequestExpires() throws Exception {
		UUID id = api.booked(hana, ride, 1, 4, 1);
		expireUnanswered();
		assertThat(api.storedStatus(id)).isEqualTo("PENDING_DRIVER_APPROVAL");
		deadlinePassed(id);
		way.requests(ride).andExpect(jsonPath("$.items.length()").value(0));
		expireUnanswered();
		expireUnanswered();
		assertThat(api.storedStatus(id)).isEqualTo("EXPIRED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		assertThat(api.history(id)).hasSize(2)
			.last()
			.isEqualTo("PENDING_DRIVER_APPROVAL>EXPIRED SYSTEM DRIVER_RESPONSE_EXPIRED");
		await(() -> events.expired(id).size() == 1);
		refused(way.accept(ride, id), 409, "INVALID_STATE");
		refused(api.quote(hana, ride, 2, 4, 1), 409, "JOIN_REQUEST_CLOSED");
	}

	@Test
	void anAnswerThatComesTooLateEndsTheRequest() throws Exception {
		UUID late = api.booked(hana, ride, 1, 4, 1);
		deadlinePassed(late);
		refused(way.accept(ride, late), 409, "INVALID_STATE");
		assertThat(api.storedStatus(late)).isEqualTo("EXPIRED");

		UUID close = api.booked(api.passenger(), ride, 1, 4, 1);
		runs.at(ride.id(), 1, Duration.ofSeconds(55));
		refused(way.accept(ride, close), 409, "PICKUP_NOT_REACHABLE");
		assertThat(api.history(close)).last().isEqualTo("PENDING_DRIVER_APPROVAL>EXPIRED SYSTEM PICKUP_NOT_REACHABLE");

		UUID lost = api.booked(api.passenger(), ride, 2, 4, 1);
		runs.silent(ride.id());
		refused(way.accept(ride, lost), 409, "PICKUP_NOT_REACHABLE");
		assertThat(api.storedStatus(lost)).isEqualTo("EXPIRED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void aDriverWhoMayNotTakeCashCannotAccept() throws Exception {
		UUID id = api.booked(hana, ride, 1, 4, 1);
		api.restrict(ride.driverId());
		refused(way.accept(ride, id), 409, "CASH_NOT_AVAILABLE");
		assertThat(api.storedStatus(id)).isEqualTo("PENDING_DRIVER_APPROVAL");
	}

	@Test
	void aRequestCanBeTakenBack() throws Exception {
		UUID id = api.booked(hana, ride, 1, 4, 1);
		String token = JsonPath.read(body(api.preview(hana, id)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fee.amountMinor").value(0))
			.andExpect(jsonPath("$.countsAgainstPassenger").value(false))), "$.previewToken");
		api.cancel(hana, id, token)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELLED"))
			.andExpect(jsonPath("$.ride.vehicle.plate").doesNotExist());
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		refused(way.accept(ride, id), 409, "INVALID_STATE");
		refused(api.quote(hana, ride, 2, 4, 1), 409, "JOIN_REQUEST_CLOSED");
	}

	// ------------------------------------------------------------------------------------------------ the vehicle moves on

	@Test
	void passingThePickupEndsTheRequestAtOnce() throws Exception {
		UUID here = api.booked(hana, ride, 1, 4, 1);
		UUID ahead = api.booked(api.passenger(), ride, 2, 4, 1);
		runs.pass(ride.id(), 1);
		await(() -> "EXPIRED".equals(api.storedStatus(here)));
		assertThat(api.history(here)).last().isEqualTo("PENDING_DRIVER_APPROVAL>EXPIRED SYSTEM PICKUP_PASSED");
		assertThat(api.storedStatus(ahead)).isEqualTo("PENDING_DRIVER_APPROVAL");
		assertThat(api.seats(ride)).containsExactly(0, 0, 1, 1);
	}

	@Test
	void theDriversDepartureEndsItToo() throws Exception {
		UUID id = api.booked(hana, ride, 1, 4, 1);
		assertThat(way.result(ride, event("DEPARTED_STOP", stop(1)))).isEqualTo("APPLIED");
		await(() -> "EXPIRED".equals(api.storedStatus(id)));
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void completingTheRideEndsOpenRequests() throws Exception {
		UUID id = api.booked(hana, ride, 3, 4, 1);
		way.complete(ride).andExpect(status().isOk()).andExpect(jsonPath("$.passengers").value(0));
		assertThat(api.history(id)).last().isEqualTo("PENDING_DRIVER_APPROVAL>EXPIRED SYSTEM RIDE_COMPLETED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	/** The seat of somebody who did not come goes to somebody further along the road. */
	@Test
	void aNoShowMakesRoomForAJoiningPassenger() throws Exception {
		Published full = way.today(1);
		UUID missing = api.booked(hana, full, 0, 4, 1);
		way.leave(full);
		Passenger joining = api.passenger();
		refused(api.quote(joining, full, 2, 4, 1), 409, "SEATS_UNAVAILABLE");
		db.execute("UPDATE ride.ride_stops SET arrived_at = now() - interval '4 minutes' WHERE ride_id = ? AND seq = 0",
				full.id());
		assertThat(way.result(full, event("NO_SHOW", about(missing) + "," + location(0)))).isEqualTo("APPLIED");
		UUID joined = api.booked(joining, full, 2, 4, 1);
		way.accept(full, joined).andExpect(status().isOk());
		assertThat(api.seats(full)).containsExactly(0, 0, 1, 1);
	}

	// ------------------------------------------------------------------------------------------------ races

	@RepeatedTest(5)
	void theLastSeatOfAStartedRideGoesToOne() throws Exception {
		Published one = way.underWay(1);
		List<Callable<String>> tasks = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			Passenger passenger = api.passenger();
			String quoteId = api.quoted(passenger, one, 1 + i % 2, 4, 1);
			tasks.add(() -> outcome(api.book(passenger, quoteId)));
		}
		assertThat(together(tasks)).containsOnlyOnce("201").containsOnly("201", "409 SEATS_UNAVAILABLE");
		assertThat(api.seats(one).get(2)).isEqualTo(1);
	}

	@RepeatedTest(3)
	void onePassengerAsksOnce() throws Exception {
		List<Callable<String>> tasks = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			String quoteId = api.quoted(hana, ride, 1, 2 + i % 3, 1);
			tasks.add(() -> outcome(api.book(hana, quoteId)));
		}
		assertThat(together(tasks)).containsOnlyOnce("201").containsOnly("201", "409 DUPLICATE_ACTIVE_BOOKING");
		assertThat(api.seats(ride).get(1)).isEqualTo(1);
	}

	/** Booked at the moment of the start: before it a booking, after it a request, never an error. */
	@RepeatedTest(10)
	void bookingRacesWithTheStart() throws Exception {
		Published soon = way.today(4);
		runs.at(soon.id(), 1, Duration.ofMinutes(5));
		String quoteId = api.quoted(hana, soon, 1, 4, 1);
		assertThat(together(List.<Callable<String>>of(() -> outcome(api.book(hana, quoteId)), () -> {
			Thread.sleep(java.util.concurrent.ThreadLocalRandom.current().nextInt(15));
			runs.start(soon.id());
			return "started";
		})).getFirst()).isEqualTo("201");
		assertThat(db.resultQuery("SELECT status || ' ' || participation_type FROM booking.bookings WHERE ride_id = ?",
				soon.id()).fetchOne(0, String.class)).isIn("CONFIRMED ADVANCE", "PENDING_DRIVER_APPROVAL EN_ROUTE");
		assertThat(api.seats(soon)).containsExactly(0, 1, 1, 1);
	}

	/** Another passenger's seats on the same sections would let a second release go through, and it would be noticed. */
	private UUID requestBesideOthers() throws Exception {
		Passenger other = api.passenger();
		UUID kept = api.booked(other, ride, 1, 4, 2);
		way.accept(ride, kept).andExpect(status().isOk());
		return api.booked(hana, ride, 1, 4, 1);
	}

	private void exactlyOneEnd(UUID id, String... possible) {
		String end = api.storedStatus(id);
		assertThat(end).isIn((Object[]) possible);
		assertThat(api.history(id)).hasSize(2);
		int left = "CONFIRMED".equals(end) ? 3 : 2;
		assertThat(api.seats(ride)).containsExactly(0, left, left, left);
	}

	@RepeatedTest(10)
	void acceptingRacesWithTheDeadline() throws Exception {
		UUID id = requestBesideOthers();
		db.execute("UPDATE booking.bookings SET driver_response_expires_at = clock_timestamp() + interval '15 milliseconds' "
				+ "WHERE id = ?", id);
		List<String> outcomes = together(List.of(() -> outcome(way.accept(ride, id)), this::expireLater,
				this::expireLater, this::expireLater));
		expireUnanswered();
		exactlyOneEnd(id, "CONFIRMED", "EXPIRED");
		assertThat(outcomes.getFirst())
			.isEqualTo("CONFIRMED".equals(api.storedStatus(id)) ? "200" : "409 INVALID_STATE");
	}

	private String expireLater() throws InterruptedException {
		Thread.sleep(15);
		return expireUnanswered();
	}

	@RepeatedTest(10)
	void allAnswersAtOnceGiveOneEnd() throws Exception {
		UUID id = requestBesideOthers();
		String token = api.token(hana, id);
		List<String> outcomes = together(List.of(() -> outcome(way.accept(ride, id)), () -> outcome(way.reject(ride, id)),
				() -> outcome(api.cancel(hana, id, token)), () -> outcome(way.accept(ride, id))));
		assertThat(outcomes).containsOnlyOnce("200").isSubsetOf("200", "409 INVALID_STATE");
		exactlyOneEnd(id, "CONFIRMED", "REJECTED", "CANCELLED");
	}

	@RepeatedTest(10)
	void acceptingRacesWithTheVehiclePassing() throws Exception {
		UUID id = requestBesideOthers();
		String accepted = together(List.<Callable<String>>of(() -> outcome(way.accept(ride, id)), () -> {
			runs.pass(ride.id(), 1);
			return "passed";
		})).getFirst();
		if ("200".equals(accepted)) {
			// Accepted first: a confirmed passenger stays, the driver has to say what became of them.
			Thread.sleep(200);
			exactlyOneEnd(id, "CONFIRMED");
			return;
		}
		assertThat(accepted).isIn("409 PICKUP_NOT_REACHABLE", "409 INVALID_STATE");
		exactlyOneEnd(id, "EXPIRED");
	}

	/** Whoever asks at the moment the vehicle passes is refused, or found by the listener: nobody waits for nothing. */
	@RepeatedTest(10)
	void askingRacesWithTheVehiclePassing() throws Exception {
		String quoteId = api.quoted(hana, ride, 1, 4, 1);
		String asked = together(List.<Callable<String>>of(() -> outcome(api.book(hana, quoteId)), () -> {
			runs.pass(ride.id(), 1);
			return "passed";
		})).getFirst();
		assertThat(asked).isIn("201", "409 PICKUP_NOT_REACHABLE");
		await(() -> db.fetch("SELECT 1 FROM booking.bookings WHERE ride_id = ? "
				+ "AND status = 'PENDING_DRIVER_APPROVAL'", ride.id()).isEmpty());
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@RepeatedTest(5)
	void completingRacesWithAsking() throws Exception {
		String quoteId = api.quoted(hana, ride, 2, 4, 1);
		List<String> outcomes = together(
				List.of(() -> outcome(api.book(hana, quoteId)), () -> outcome(way.complete(ride))));
		assertThat(outcomes.get(0)).isIn("201", "409 RIDE_NOT_BOOKABLE");
		assertThat(outcomes.get(1)).isEqualTo("200");
		assertThat(db.fetch("SELECT 1 FROM booking.bookings WHERE ride_id = ? "
				+ "AND status IN ('PENDING_DRIVER_APPROVAL', 'CONFIRMED')", ride.id())).isEmpty();
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void upcomingShowsTheRequest() throws Exception {
		UUID id = api.booked(hana, ride, 2, 4, 1);
		api.send(hana, get("/v1/bookings"), "")
			.andExpect(jsonPath("$.items[0].id").value(id.toString()))
			.andExpect(jsonPath("$.items[0].enRoute.stopsAway").value(2));
	}

}
