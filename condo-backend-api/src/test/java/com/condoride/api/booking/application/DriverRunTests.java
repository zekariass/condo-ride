package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.BookingEvents.CashCollectionRecorded;
import com.condoride.api.booking.application.BookingEvents.PassengerBoarded;
import com.condoride.api.booking.application.BookingEvents.PassengerDroppedOff;
import com.condoride.api.booking.application.BookingEvents.PassengerNoShow;
import com.condoride.api.booking.application.BookingTransitions.BookingChanged;
import com.condoride.api.platform.realtime.Realtime.UserQueue;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RidePassengers;
import com.condoride.api.ride.application.RidePassengers.Count;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.booking.application.BookingApi.await;
import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.OnTheWay.about;
import static com.condoride.api.booking.application.OnTheWay.board;
import static com.condoride.api.booking.application.OnTheWay.event;
import static com.condoride.api.booking.application.OnTheWay.location;
import static com.condoride.api.booking.application.OnTheWay.paid;
import static com.condoride.api.booking.application.OnTheWay.stop;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Manifest, boarding, no-shows, cash, drop-offs and completing a ride (API specification §3.7, §3.8). */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
@ExtendWith(OutputCaptureExtension.class)
class DriverRunTests {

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
	BoardingCodes codes;

	private BookingApi api;

	private OnTheWay way;

	private Passenger hana;

	/** 4 seats, 5 stops. */
	private Published ride;

	@BeforeEach
	void setUp() throws Exception {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, runs);
		hana = api.passenger();
		ride = way.today(4);
	}

	private String pin(Passenger passenger, UUID bookingId) throws Exception {
		return read(api.view(passenger, bookingId), "$.boarding.pin");
	}

	private String qr(Passenger passenger, UUID bookingId) throws Exception {
		return read(api.view(passenger, bookingId), "$.boarding.qrPayload");
	}

	private static String wrong(String pin) {
		return "%04d".formatted((Integer.parseInt(pin) + 1) % 10_000);
	}

	// ------------------------------------------------------------------------------------------------ manifest

	@Test
	void theManifestHoldsWhatIsNeededToBoardOfflineAndNothingMore() throws Exception {
		UUID id = api.booked(hana, ride, 1, 3, 2);
		Passenger gone = api.passenger();
		UUID cancelled = api.booked(gone, ride, 0, 1, 1);
		api.cancel(gone, cancelled, api.token(gone, cancelled)).andExpect(status().isOk());
		String pin = pin(hana, id);
		String qr = qr(hana, id);

		String manifest = body(way.manifest(ride)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.rideId").value(ride.id().toString()))
			.andExpect(jsonPath("$.status").value("PUBLISHED"))
			.andExpect(jsonPath("$.stops.length()").value(5))
			.andExpect(jsonPath("$.stops[0].pickup").value(true))
			.andExpect(jsonPath("$.stops[0].dropoff").value(false))
			.andExpect(jsonPath("$.stops[4].nameAm").value("ፌርማታ 4"))
			.andExpect(jsonPath("$.passengers.length()").value(1))
			.andExpect(jsonPath("$.passengers[0].bookingId").value(id.toString()))
			.andExpect(jsonPath("$.passengers[0].firstName").value("Hana"))
			.andExpect(jsonPath("$.passengers[0].seats").value(2))
			.andExpect(jsonPath("$.passengers[0].pickupSeq").value(1))
			.andExpect(jsonPath("$.passengers[0].dropoffSeq").value(3))
			.andExpect(jsonPath("$.passengers[0].payable.amountMinor").value(way.payable(id)))
			.andExpect(jsonPath("$.passengers[0].cashCollectionStatus").value("PENDING"))
			.andExpect(jsonPath("$.passengers[0].boardedAt").doesNotExist()));
		assertThat(manifest).doesNotContain("Bekele", "+251", "phone", qr, "\"" + pin + "\"", "\"pin\"", "qrPayload");
		assertThat(JsonPath.<String>read(manifest, "$.passengers[0].pinCheck")).isEqualTo(HexFormat.of()
			.formatHex(MessageDigest.getInstance("SHA-256").digest((id + ":" + pin).getBytes(StandardCharsets.UTF_8))));
		byte[] raw = java.util.Base64.getUrlDecoder().decode(JsonPath.<String>read(manifest, "$.publicKey"));
		assertThat(raw).hasSize(32);
		assertThat(HexFormat.of().formatHex(codes.publicKey().getEncoded())).endsWith(HexFormat.of().formatHex(raw));
	}

	@Test
	void onlyTheRidesDriverHasAccess() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 1);
		Passenger stranger = OnTheWay.driver(way.today(2));
		String base = "/v1/driver/rides/" + ride.id();
		refused(api.send(stranger, get(base + "/manifest"), ""), 404, "NOT_FOUND");
		refused(api.send(stranger, get(base + "/requests"), ""), 404, "NOT_FOUND");
		refused(api.send(stranger, post(base + "/events"),
				"{\"events\":[" + event("DROPPED_OFF", about(id)) + "]}"), 404, "NOT_FOUND");
		refused(api.send(stranger, post(base + "/complete").header("Idempotency-Key", UUID.randomUUID().toString()),
				"{}"), 404, "NOT_FOUND");
		for (String answer : List.of("accept", "reject")) {
			refused(api.send(stranger, post("/v1/driver/bookings/" + id + "/" + answer).header("Idempotency-Key",
					UUID.randomUUID().toString()), "{}"), 404, "NOT_FOUND");
		}
		// A passenger is no driver.
		refused(api.send(hana, get(base + "/manifest"), ""), 403, "FORBIDDEN");
	}

	// ------------------------------------------------------------------------------------------------ boarding

	@Test
	void aPassengerBoardsWithPinOrQrOrByName() throws Exception {
		Passenger second = api.passenger();
		Passenger third = api.passenger();
		UUID byPin = api.booked(hana, ride, 0, 4, 1);
		UUID byQr = api.booked(second, ride, 0, 2, 2);
		UUID byName = api.booked(third, ride, 0, 2, 1);
		String pin = pin(hana, byPin);
		String qr = qr(second, byQr);
		assertThat(way.result(ride, board(byPin, "PIN", pin))).as("before it is ready").isEqualTo("REJECTED INVALID_STATE");
		runs.ready(ride.id());
		assertThat(way.results(ride, board(byPin, "PIN", wrong(pin)), board(byPin, "PIN", pin), board(byQr, "QR", qr),
				board(byName, "MANUAL", null), board(byName, "MANUAL", null)))
			.containsExactly("REJECTED CODE_INVALID", "APPLIED", "APPLIED", "APPLIED", "REJECTED INVALID_STATE");

		api.view(hana, byPin)
			.andExpect(jsonPath("$.status").value("BOARDED"))
			.andExpect(jsonPath("$.boardedAt").isNotEmpty())
			.andExpect(jsonPath("$.boarding").doesNotExist())
			.andExpect(jsonPath("$.cancellable").value(false));
		assertThat(api.history(byName)).last().isEqualTo("CONFIRMED>BOARDED DRIVER MANUAL");
		assertThat(db.resultQuery("SELECT boarding_method FROM booking.bookings WHERE id = ?", byQr).fetchOne(0, String.class))
			.isEqualTo("QR");
		assertThat(api.seats(ride)).containsExactly(4, 4, 1, 1);
		await(() -> events.of(PassengerBoarded.class, event -> event.rideId().equals(ride.id())).size() == 3);
		assertThat(realtime.to(hana.id(), UserQueue.BOOKINGS)).last()
			.isInstanceOfSatisfying(BookingChanged.class,
					message -> assertThat(message.status()).isEqualTo(BookingStatus.BOARDED));
		assertThat(passengers.count(ride.id()).boarded()).isEqualTo(4);
	}

	@Test
	void aCodeOfAnotherBookingOrRideDoesNotBoard() throws Exception {
		Passenger second = api.passenger();
		UUID id = api.booked(hana, ride, 0, 4, 1);
		UUID other = api.booked(second, ride, 0, 4, 1);
		String expired = codes.qrPayload(id, ride.id(), 1, Instant.now().minusSeconds(60));
		String moreSeats = codes.qrPayload(id, ride.id(), 2, Instant.now().plusSeconds(600));
		String otherRide = codes.qrPayload(id, UUID.randomUUID(), 1, Instant.now().plusSeconds(600));
		String mine = qr(hana, id);
		runs.ready(ride.id());
		// 5 wrong ones per booking are allowed
		assertThat(way.results(ride, board(id, "QR", qr(second, other)), board(id, "QR", expired), board(id, "QR", moreSeats),
				board(id, "QR", otherRide), board(other, "QR", mine), board(other, "QR", "v1.x.y"),
				board(other, "QR", mine.substring(0, mine.length() - 4) + "AAAA")))
			.containsOnly("REJECTED CODE_INVALID");
		assertThat(way.result(ride, board(id, "QR", mine))).isEqualTo("APPLIED");
	}

	@Test
	void afterSomeWrongCodesOnlyTheNameIsLeft() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 1);
		String pin = pin(hana, id);
		runs.ready(ride.id());
		String guess = board(id, "PIN", wrong(pin));
		for (int i = 0; i < 3; i++) {
			// Sending the same event again is not another try.
			assertThat(way.result(ride, guess)).isEqualTo("REJECTED CODE_INVALID");
		}
		for (int i = 0; i < 4; i++) {
			assertThat(way.result(ride, board(id, "PIN", wrong(pin)))).isEqualTo("REJECTED CODE_INVALID");
		}
		assertThat(way.result(ride, board(id, "PIN", pin))).isEqualTo("REJECTED CODE_INVALID");
		assertThat(way.result(ride, board(id, "MANUAL", null))).isEqualTo("APPLIED");
	}

	@Test
	void codesAreNeitherStoredNorLoggedNorReturned(CapturedOutput output) throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 1);
		String qr = qr(hana, id);
		String pin = pin(hana, id);
		runs.ready(ride.id());
		String wrongPin = "x" + pin + "x";
		String broken = "v1." + "secretpayload".repeat(5) + ".sig";
		String answers = body(way.send(ride, board(id, "PIN", wrongPin), board(id, "QR", broken), board(id, "QR", qr)));
		String tooLong = body(refused(way.send(ride, board(id, "QR", "leaked".repeat(200))), 400, "VALIDATION_FAILED"));
		String unreadable = body(way.send(ride, "{\"code\":\"" + qr + "\",\"type\":\"NOPE\"}")
			.andExpect(status().isBadRequest()));
		String stored = db.fetch("SELECT * FROM booking.driver_ride_events WHERE ride_id = ?", ride.id()).formatJSON()
				+ db.fetch("SELECT * FROM booking.booking_status_history WHERE booking_id = ?", id).formatJSON()
				+ db.fetch("SELECT * FROM platform.event_publication").formatJSON();
		assertThat(answers + tooLong + unreadable + stored + output.getAll()).doesNotContain(qr, wrongPin, broken,
				"secretpayload", "leakedleaked");
	}

	// ------------------------------------------------------------------------------------------------ no-show

	@Test
	void aNoShowNeedsTheGracePeriodAndFreesTheSeats() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 3);
		way.shouldHaveLeft(ride, Duration.ofMinutes(4));
		runs.ready(ride.id());
		Instant now = Instant.now();
		assertThat(way.result(ride, event("NO_SHOW", about(id) + "," + location(0)))).as("not arrived")
			.isEqualTo("REJECTED GRACE_NOT_OVER");
		// Came 170 s ago: the grace period of 3 minutes is not over, although the departure was 4 minutes ago.
		assertThat(way.results(ride, event(UUID.randomUUID(), "ARRIVED_AT_STOP", now.minusSeconds(170), stop(0)),
				event(UUID.randomUUID(), "NO_SHOW", now, about(id) + "," + location(0)),
				event(UUID.randomUUID(), "NO_SHOW", now.plusSeconds(11), about(id) + "," + location(0))))
			.containsExactly("APPLIED", "REJECTED GRACE_NOT_OVER", "APPLIED");
		assertThat(api.storedStatus(id)).isEqualTo("NO_SHOW");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		assertThat(way.result(ride, board(id, "MANUAL", null))).isEqualTo("REJECTED INVALID_STATE");
		await(() -> events.of(PassengerNoShow.class, event -> event.bookingId().equals(id)).size() == 1);
		assertThat(events.of(PassengerNoShow.class, event -> event.bookingId().equals(id)).getFirst().flagged()).isFalse();
	}

	@Test
	void aDoubtfulNoShowIsAppliedAndFlagged() throws Exception {
		UUID far = api.booked(hana, ride, 0, 4, 1);
		UUID nowhere = api.booked(api.passenger(), ride, 0, 4, 1);
		UUID passedBy = api.booked(api.passenger(), ride, 1, 4, 1);
		way.shouldHaveLeft(ride, Duration.ofMinutes(20));
		runs.ready(ride.id());
		String nearby = event("NO_SHOW", about(far) + ",\"location\":{\"lat\":9.0128,\"lng\":38.7}");
		assertThat(way.results(ride,
				event(UUID.randomUUID(), "ARRIVED_AT_STOP", Instant.now().minusSeconds(600), stop(0)), nearby,
				event("NO_SHOW", about(nowhere)), nearby))
			.containsExactly("APPLIED", "APPLIED flagged", "APPLIED flagged", "DUPLICATE flagged");
		// The vehicle went by the second stop, and the driver never said that it was there.
		runs.start(ride.id());
		runs.at(ride.id(), 2, Duration.ofMinutes(5));
		assertThat(way.result(ride, event("NO_SHOW", about(passedBy) + "," + location(1)))).isEqualTo("APPLIED flagged");
		assertThat(db.resultQuery("SELECT flag FROM booking.driver_ride_events WHERE ride_id = ? AND flag IS NOT NULL ORDER BY flag",
				ride.id()).fetch(0, String.class)).containsExactly("ARRIVAL_NOT_RECORDED", "FAR_FROM_STOP", "NO_LOCATION");
	}

	// ------------------------------------------------------------------------------------------------ cash, drop-off

	@Test
	void cashIsRecordedBeforeTheDropOffAndCanBeCorrected() throws Exception {
		UUID id = api.booked(hana, ride, 0, 2, 2);
		long payable = way.payable(id);
		way.leave(ride);
		assertThat(way.results(ride, paid(id, payable), board(id, "MANUAL", null), event("DROPPED_OFF", about(id)),
				paid(id, payable - 1), event("CASH_COLLECTED", about(id)), paid(id, payable), paid(id, payable),
				event("DROPPED_OFF", about(id)), event("CASH_NOT_COLLECTED", about(id)), event("DROPPED_OFF", about(id))))
			.containsExactly("REJECTED INVALID_STATE", "APPLIED", "REJECTED CASH_NOT_RECORDED",
					"REJECTED CASH_AMOUNT_MISMATCH", "REJECTED CASH_AMOUNT_MISMATCH", "APPLIED", "REJECTED INVALID_STATE",
					"APPLIED", "APPLIED", "REJECTED INVALID_STATE");
		api.view(hana, id)
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.cashCollectionStatus").value("NOT_COLLECTED"))
			.andExpect(jsonPath("$.droppedOffAt").isNotEmpty());
		assertThat(api.seats(ride)).as("a finished trip keeps its seats").containsExactly(2, 2, 0, 0);
		await(() -> events.of(CashCollectionRecorded.class, event -> event.bookingId().equals(id)).size() == 2
				&& events.of(PassengerDroppedOff.class, event -> event.bookingId().equals(id)).size() == 1);

		assertThat(way.complete(ride).andReturn().getResponse().getStatus()).isEqualTo(200);
		assertThat(way.result(ride, paid(id, payable))).as("after the ride").isEqualTo("REJECTED INVALID_STATE");
	}

	// ------------------------------------------------------------------------------------------------ events

	@Test
	void eventsAreCheckedOneByOne() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 1);
		UUID elsewhere = api.booked(api.passenger(), way.today(2), 0, 4, 1);
		way.leave(ride);
		Instant now = Instant.now();
		assertThat(way.results(ride, event("BOARDED", about(id)), event("BOARDED", "\"method\":\"MANUAL\""),
				event("BOARDED", about(id) + ",\"method\":\"PIN\""), event("ARRIVED_AT_STOP", ""),
				event("ARRIVED_AT_STOP", stop(9)), board(elsewhere, "MANUAL", null),
				event(UUID.randomUUID(), "DEPARTED_STOP", now.plusSeconds(150), stop(1)),
				event(UUID.randomUUID(), "DEPARTED_STOP", now.minus(Duration.ofHours(3)), stop(1)),
				event(UUID.randomUUID(), "DEPARTED_STOP", Instant.MAX, stop(1)),
				event(UUID.randomUUID(), "ARRIVED_AT_STOP", now.plusSeconds(100), stop(1)), event("DEPARTED_STOP", stop(1))))
			.containsExactly("REJECTED VALIDATION_FAILED", "REJECTED VALIDATION_FAILED", "REJECTED VALIDATION_FAILED",
					"REJECTED VALIDATION_FAILED", "REJECTED NOT_FOUND", "REJECTED NOT_FOUND",
					"REJECTED TIMESTAMP_IMPLAUSIBLE", "REJECTED TIMESTAMP_IMPLAUSIBLE", "REJECTED TIMESTAMP_IMPLAUSIBLE",
					"APPLIED", "APPLIED");
		assertThat(api.storedStatus(elsewhere)).isEqualTo("CONFIRMED");

		refused(way.send(ride), 400, "VALIDATION_FAILED");
		refused(way.send(ride, Collections.nCopies(51, event("DEPARTED_STOP", stop(1))).toArray(String[]::new)), 400,
				"VALIDATION_FAILED");
		refused(way.send(ride, "{\"type\":\"DEPARTED_STOP\"}"), 400, "VALIDATION_FAILED");
	}

	@Test
	void anIdStandsForOneEvent() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 1);
		runs.ready(ride.id());
		UUID eventId = UUID.randomUUID();
		Instant at = Instant.now();
		String manual = about(id) + ",\"method\":\"MANUAL\"";
		assertThat(way.result(ride, event(eventId, "BOARDED", at, manual))).isEqualTo("APPLIED");
		assertThat(way.results(ride, event(eventId, "BOARDED", at, manual + ",\"offline\":true"),
				event(eventId, "BOARDED", at.plusSeconds(1), manual), event(eventId, "DROPPED_OFF", at, about(id))))
			.containsExactly("DUPLICATE", "REJECTED EVENT_ID_REUSED", "REJECTED EVENT_ID_REUSED");
		// Another driver with the same id learns nothing about it.
		Published other = way.today(2);
		runs.ready(other.id());
		assertThat(way.result(other, event(eventId, "ARRIVED_AT_STOP", at, stop(0)))).isEqualTo("REJECTED EVENT_ID_REUSED");
	}

	/** A whole ride without a connection, sent afterwards, twice. */
	@Test
	void anOfflineBatchCanBeReplayed() throws Exception {
		Passenger second = api.passenger();
		UUID carried = api.booked(hana, ride, 0, 2, 2);
		UUID missing = api.booked(second, ride, 0, 4, 1);
		String pin = pin(hana, carried);
		way.shouldHaveLeft(ride, Duration.ofMinutes(50));
		runs.start(ride.id());
		// The start marked the first stop as left; its arrival was 50 minutes ago.
		db.execute("UPDATE ride.ride_stops SET arrived_at = now() - interval '50 minutes' WHERE ride_id = ? AND seq = 0",
				ride.id());
		Instant t = Instant.now().minus(Duration.ofMinutes(45));
		String[] batch = { event(UUID.randomUUID(), "BOARDED", t,
				about(carried) + ",\"offline\":true,\"method\":\"PIN\",\"code\":\"" + pin + "\""),
				event(UUID.randomUUID(), "NO_SHOW", t.plusSeconds(60), about(missing) + ",\"offline\":true," + location(0)),
				event(UUID.randomUUID(), "ARRIVED_AT_STOP", t.plusSeconds(600), stop(1)),
				event(UUID.randomUUID(), "DEPARTED_STOP", t.plusSeconds(700), stop(1)),
				event(UUID.randomUUID(), "DROPPED_OFF", t.plusSeconds(1200), about(carried)),
				event(UUID.randomUUID(), "CASH_COLLECTED", t.plusSeconds(1210),
						about(carried) + ",\"amountMinor\":" + way.payable(carried)),
				event(UUID.randomUUID(), "DROPPED_OFF", t.plusSeconds(1220), about(carried)) };
		assertThat(way.results(ride, batch)).containsExactly("APPLIED", "APPLIED", "APPLIED", "APPLIED",
				"REJECTED CASH_NOT_RECORDED", "APPLIED", "APPLIED");
		String before = snapshot();
		// The answer got lost.
		assertThat(way.results(ride, batch)).containsExactly("DUPLICATE", "DUPLICATE", "DUPLICATE", "DUPLICATE",
				"REJECTED CASH_NOT_RECORDED", "DUPLICATE", "DUPLICATE");
		assertThat(snapshot()).isEqualTo(before);
		assertThat(api.history(carried)).containsExactly("null>CONFIRMED PASSENGER -", "CONFIRMED>BOARDED DRIVER PIN",
				"BOARDED>COMPLETED DRIVER -");
		assertThat(api.seats(ride)).containsExactly(2, 2, 0, 0);
		assertThat(db.resultQuery("SELECT boarded_at FROM booking.bookings WHERE id = ?", carried).fetchOne(0, Instant.class))
			.as("the phone's time").isBetween(t.minusMillis(1), t.plusMillis(1));
	}

	private String snapshot() {
		// As text: without its generated table jOOQ cannot read the location of a block.
		return db.fetch("SELECT to_jsonb(b)::text FROM booking.bookings b WHERE ride_id = ? ORDER BY id", ride.id()).formatJSON()
				+ db.fetch("SELECT seq, seats_reserved, version FROM ride.ride_segments WHERE ride_id = ? ORDER BY seq",
						ride.id()).formatJSON()
				+ db.fetch("SELECT * FROM booking.driver_ride_events WHERE ride_id = ? ORDER BY event_id", ride.id())
					.formatJSON();
	}

	/** The phone sends its queue again while the first call is still working. */
	@RepeatedTest(3)
	void theSameBatchTwiceAtOnceIsAppliedOnce() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 1);
		api.booked(api.passenger(), ride, 0, 4, 1);
		way.leave(ride);
		runs.at(ride.id(), 1, Duration.ofMinutes(5));
		String[] batch = { board(id, "MANUAL", null), paid(id, way.payable(id)), event("DROPPED_OFF", about(id)) };
		List<List<String>> answers = together(Collections.nCopies(4, () -> way.results(ride, batch)));
		for (int i = 0; i < batch.length; i++) {
			int index = i;
			assertThat(answers.stream().map(results -> results.get(index)).toList()).containsOnlyOnce("APPLIED")
				.containsOnly("APPLIED", "DUPLICATE");
		}
		assertThat(api.history(id)).hasSize(3);
		assertThat(api.seats(ride)).containsExactly(2, 2, 2, 2);
	}

	/** The passenger cancels while the driver boards them: one of the two happens. */
	@RepeatedTest(5)
	void boardingAndCancellingAtOnce() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 1);
		runs.ready(ride.id());
		String token = api.token(hana, id);
		List<String> outcomes = together(List.of(() -> way.result(ride, board(id, "MANUAL", null)),
				() -> BookingApi.outcome(api.cancel(hana, id, token))));
		assertThat(outcomes).isIn(List.of("APPLIED", "409 INVALID_STATE"), List.of("REJECTED INVALID_STATE", "200"));
		assertThat(api.seats(ride).getFirst()).isEqualTo("APPLIED".equals(outcomes.getFirst()) ? 1 : 0);
	}

	// ------------------------------------------------------------------------------------------------ completing

	@Test
	void aRideEndsWhenNobodyIsOpen() throws Exception {
		UUID paying = api.booked(hana, ride, 0, 4, 2);
		UUID refusing = api.booked(api.passenger(), ride, 0, 2, 1);
		UUID missing = api.booked(api.passenger(), ride, 0, 4, 1);
		refused(way.complete(ride), 409, "INVALID_STATE");
		way.leave(ride);
		way.results(ride, board(paying, "MANUAL", null), board(refusing, "MANUAL", null),
				event("CASH_NOT_COLLECTED", about(refusing)));
		assertThat(BookingApi.<List<String>>read(refused(way.complete(ride), 409, "BOOKINGS_UNRESOLVED"), "$.bookingIds"))
			.containsExactlyInAnyOrder(paying.toString(), missing.toString());

		db.execute("UPDATE ride.ride_stops SET arrived_at = now() - interval '4 minutes' WHERE ride_id = ? AND seq = 0",
				ride.id());
		assertThat(way.results(ride, paid(paying, way.payable(paying)),
				event("NO_SHOW", about(missing) + "," + location(0)))).containsExactly("APPLIED", "APPLIED");
		var fares = db.fetchOne("SELECT fare_total_minor, commission_minor FROM booking.bookings WHERE id = ?", paying);
		long fare = fares.get(0, Long.class);
		long commission = fares.get(1, Long.class);
		way.complete(ride)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("COMPLETED"))
			.andExpect(jsonPath("$.completedAt").isNotEmpty())
			.andExpect(jsonPath("$.passengers").value(3))
			.andExpect(jsonPath("$.noShows").value(1))
			.andExpect(jsonPath("$.earnings.cashFares.amountMinor").value(fare))
			.andExpect(jsonPath("$.earnings.digitalFares.amountMinor").value(0))
			.andExpect(jsonPath("$.earnings.commission.amountMinor").value(commission))
			.andExpect(jsonPath("$.earnings.net.amountMinor").value(fare - commission));
		assertThat(List.of(api.storedStatus(paying), api.storedStatus(refusing), api.storedStatus(missing)))
			.containsExactly("COMPLETED", "COMPLETED", "NO_SHOW");
		assertThat(api.seats(ride)).containsExactly(3, 3, 2, 2);
		refused(way.complete(ride), 409, "INVALID_STATE");
	}

	/** An unanswerable phone clock must not keep a ride open for ever. */
	@Test
	void anImpossibleTimeOfCompletionIsReplaced() throws Exception {
		way.leave(ride);
		String at = read(api.send(OnTheWay.driver(ride), post("/v1/driver/rides/" + ride.id() + "/complete")
			.header("Idempotency-Key", UUID.randomUUID().toString()), "{\"deviceRecordedAt\":\"2001-01-01T00:00:00Z\"}")
			.andExpect(status().isOk()), "$.completedAt");
		assertThat(Instant.parse(at)).isAfter(Instant.now().minusSeconds(60));
	}

	// ------------------------------------------------------------------------------------------------ for the ride module

	@Test
	void theRideModuleLearnsWhoIsStillOpen() throws Exception {
		UUID first = api.booked(hana, ride, 0, 2, 2);
		UUID second = api.booked(api.passenger(), ride, 1, 4, 1);
		assertThat(passengers.notResolvedAt(ride.id(), 0)).containsExactly(first);
		assertThat(passengers.notResolvedAt(ride.id(), 1)).containsExactly(first, second);
		Count count = passengers.count(ride.id());
		assertThat(count.passengers()).isEqualTo(3);
		assertThat(count.boarded()).isZero();
		assertThat(count.revenueMinor()).isEqualTo(way.payable(first) + way.payable(second));
		assertThat(passengers.count(UUID.randomUUID())).isEqualTo(new Count(0, 0, 0));
		assertThat(passengers.mayFollow(ride.id(), hana.id())).isTrue();
		assertThat(passengers.mayFollow(ride.id(), api.passenger().id())).isFalse();

		way.leave(ride);
		way.results(ride, board(first, "MANUAL", null), event("CASH_NOT_COLLECTED", about(first)));
		assertThat(passengers.notResolvedAt(ride.id(), 1)).containsExactly(second);
		assertThat(passengers.mayFollow(ride.id(), hana.id())).isTrue();
		way.results(ride, event("DROPPED_OFF", about(first)));
		assertThat(passengers.mayFollow(ride.id(), hana.id())).as("after getting off").isFalse();
	}

	@Test
	void aRideThatDoesNotTakePlaceFreesItsPassengers() throws Exception {
		UUID id = api.booked(hana, ride, 0, 4, 2);
		runs.notOperated(ride.id(), ride.driverId(), "MINIMUM_NOT_REACHED");
		await(() -> "CANCELLED".equals(api.storedStatus(id)));
		api.view(hana, id)
			.andExpect(jsonPath("$.cancelledBy").value("SYSTEM"))
			.andExpect(jsonPath("$.cancelReason").value("RIDE_NOT_OPERATED"));
		assertThat(api.history(id)).last().isEqualTo("CONFIRMED>CANCELLED SYSTEM MINIMUM_NOT_REACHED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

}
