package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.security.Signature;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.StaffTokens;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.RideBookings.Confirmed;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideEvents.RideCancelled;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideStatus;
import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.booking.application.BookingApi.await;
import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.booking;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.ride.application.PublishedRides.morning;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Quotes, cash bookings, lists, cancellation and expiry (API specification §2.4, §3.5). */
@IntegrationTest
class BookingTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	BookingEventProbe events;

	@Autowired
	BoardingCodes codes;

	@Autowired
	RideBookings rideBookings;

	@Autowired
	HoldExpiry expiry;

	@Autowired
	Scheduler scheduler;

	@Autowired
	ApplicationEventPublisher publisher;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	MeterRegistry numbers;

	private BookingApi api;

	private Passenger passenger;

	/** 4 seats, 5 stops. */
	private Published ride;

	@BeforeEach
	void setUp() throws Exception {
		api = new BookingApi(mvc, db, tokens);
		passenger = api.passenger();
		ride = api.rides.publish(morning(2), 4);
	}

	// ------------------------------------------------------------------------------------------------ quote

	@Test
	void aQuoteShowsTheFareAndReservesNothing() throws Exception {
		String quote = body(api.quote(passenger, ride, 1, 3, 2)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.platformDiscount.amountMinor").value(0))
			.andExpect(jsonPath("$.tax.amountMinor").value(0)));
		int perSeat = JsonPath.read(quote, "$.farePerSeat.amountMinor");
		assertThat(perSeat).isPositive();
		assertThat(JsonPath.<Integer>read(quote, "$.total.amountMinor")).isEqualTo(2 * perSeat);
		assertThat(JsonPath.<Integer>read(quote, "$.payable.amountMinor")).isEqualTo(2 * perSeat);
		assertThat(JsonPath.<List<Integer>>read(quote, "$.lines[*].amount.amountMinor").stream().mapToInt(i -> i).sum())
			.isEqualTo(perSeat);
		assertThat(Instant.parse(JsonPath.read(quote, "$.expiresAt"))).isAfter(Instant.now().plusSeconds(500));
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void quotesAreLimitedPerPassenger() throws Exception {
		for (int i = 0; i < 30; i++) {
			api.quote(passenger, ride, 0, 4, 1).andExpect(status().isCreated());
		}
		refused(api.quote(passenger, ride, 0, 4, 1), 429, "RATE_LIMITED").andExpect(header().exists("Retry-After"));
		api.quote(api.passenger(), ride, 0, 4, 1).andExpect(status().isCreated());
	}

	// ------------------------------------------------------------------------------------------------ booking

	@Test
	void aCashBookingIsConfirmedAtOnce() throws Exception {
		double before = numbers.counter("condoride.bookings", "from", "NONE", "to", "CONFIRMED").count();
		db.execute("UPDATE geo.places SET instructions_en = 'Under the bridge' WHERE id = ?", ride.places().get(1));
		// The account's name is what the driver typed; passengers see the one verified with the documents.
		db.execute("UPDATE identity.users SET first_name = 'Speedy' WHERE id = ?", ride.driverId());
		String quoteId = api.quoted(passenger, ride, 1, 3, 2);
		int perSeat = db.resultQuery("SELECT fare_per_seat_minor::int FROM pricing.fare_quotes WHERE id = ?::uuid", quoteId)
			.fetchOne(0, Integer.class);
		String created = body(api.book(passenger, quoteId)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.ride.id").value(ride.id().toString()))
			.andExpect(jsonPath("$.ride.status").value("PUBLISHED"))
			.andExpect(jsonPath("$.ride.route.id").value(ride.routeId().toString()))
			.andExpect(jsonPath("$.ride.departureAt").value(ride.departureAt().toString()))
			.andExpect(jsonPath("$.ride.vehicle.make").value("Toyota"))
			.andExpect(jsonPath("$.ride.vehicle.plate").value(org.hamcrest.Matchers.startsWith("3 AA ")))
			.andExpect(jsonPath("$.ride.driver.firstName").value("Abel"))
			.andExpect(jsonPath("$.ride.driver.photoId").value(RideFixtures.photoOf(db, ride.driverId())))
			.andExpect(jsonPath("$.ride.driver.length()").value(2))
			.andExpect(jsonPath("$.pickup.seq").value(1))
			.andExpect(jsonPath("$.pickup.placeId").value(ride.places().get(1).toString()))
			.andExpect(jsonPath("$.pickup.nameAm").value("ፌርማታ 1"))
			.andExpect(jsonPath("$.pickup.location.lat").value(9.01))
			.andExpect(jsonPath("$.pickup.instructionsEn").value("Under the bridge"))
			.andExpect(jsonPath("$.pickup.at").value(ride.departureAt().plusSeconds(600).toString()))
			.andExpect(jsonPath("$.dropoff.seq").value(3))
			.andExpect(jsonPath("$.dropoff.instructionsEn").doesNotExist())
			.andExpect(jsonPath("$.dropoff.at").value(ride.departureAt().plusSeconds(1800).toString()))
			.andExpect(jsonPath("$.seats").value(2))
			.andExpect(jsonPath("$.fare.farePerSeat.amountMinor").value(perSeat))
			.andExpect(jsonPath("$.fare.payable.amountMinor").value(2 * perSeat))
			.andExpect(jsonPath("$.paymentMethod").value("CASH"))
			.andExpect(jsonPath("$.paymentStatus").value("NOT_REQUIRED"))
			.andExpect(jsonPath("$.cashCollectionStatus").value("PENDING"))
			.andExpect(jsonPath("$.participationType").value("ADVANCE"))
			.andExpect(jsonPath("$.cancellable").value(true))
			.andExpect(jsonPath("$.cancelledAt").doesNotExist()));
		UUID id = UUID.fromString(JsonPath.read(created, "$.id"));
		assertThat(JsonPath.<String>read(created, "$.code")).matches("CR-[2-9A-HJKMNP-Z]{5}");

		assertThat(body(api.view(passenger, id).andExpect(status().isOk()))).isEqualTo(created);
		assertThat(api.seats(ride)).containsExactly(0, 2, 2, 0);
		assertThat(api.history(id)).containsExactly("null>CONFIRMED PASSENGER -");
		assertThat(numbers.counter("condoride.bookings", "from", "NONE", "to", "CONFIRMED").count()).isEqualTo(before + 1);
		await(() -> events.confirmed(id).size() == 1);
		assertThat(events.confirmed(id).getFirst().seats()).isEqualTo(2);
		// What the driver and other modules see
		api.rides.asDriver(ride).andExpect(jsonPath("$.seatsBooked").value(2));
		UUID empty = UUID.randomUUID();
		assertThat(rideBookings.confirmed(List.of(ride.id(), empty))).containsEntry(ride.id(), new Confirmed(2, 2L * perSeat))
			.containsEntry(empty, new Confirmed(0, 0));
		assertThat(rideBookings.confirmed(List.of())).isEmpty();
		assertThat(rideBookings.hasBooking(ride.id(), passenger.id())).isTrue();
		assertThat(rideBookings.hasBooking(ride.id(), ride.driverId())).isFalse();
	}

	@Test
	void thePinAndTheQrCodeAreReadableOnlyByThePassenger() throws Exception {
		String key = UUID.randomUUID().toString();
		String created = body(api.book(passenger, api.quoted(passenger, ride, 0, 4, 1), key).andExpect(status().isCreated()));
		UUID id = UUID.fromString(JsonPath.read(created, "$.id"));
		String pin = JsonPath.read(created, "$.boarding.pin");
		assertThat(pin).matches("\\d{4}");

		String[] qr = JsonPath.<String>read(created, "$.boarding.qrPayload").split("\\.");
		Signature signature = Signature.getInstance("Ed25519");
		signature.initVerify(codes.publicKey());
		signature.update((qr[0] + "." + qr[1]).getBytes(StandardCharsets.US_ASCII));
		assertThat(signature.verify(Base64.getUrlDecoder().decode(qr[2]))).isTrue();
		String payload = new String(Base64.getUrlDecoder().decode(qr[1]), StandardCharsets.UTF_8);
		assertThat(JsonPath.<String>read(payload, "$.b")).isEqualTo(id.toString());
		assertThat(JsonPath.<Integer>read(payload, "$.exp").longValue())
			.isEqualTo(ride.departureAt().plusSeconds(2400).plus(Duration.ofHours(3)).getEpochSecond());

		// Neither the booking nor the stored idempotent answer holds them in clear.
		byte[] stored = db.resultQuery("SELECT boarding_pin_enc FROM booking.bookings WHERE id = ?", id)
			.fetchOne(0, byte[].class);
		assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain(pin);
		String replayable = db.resultQuery("SELECT response_body FROM platform.idempotency_records WHERE key = ?", key)
			.fetchOne(0, String.class);
		assertThat(replayable).startsWith("enc:").doesNotContain("boarding", qr[2]);
	}

	@Test
	void theSameKeyBooksOnce() throws Exception {
		String quoteId = api.quoted(passenger, ride, 0, 2, 1);
		String key = UUID.randomUUID().toString();
		String first = body(api.book(passenger, quoteId, key).andExpect(status().isCreated()));
		String second = body(api.book(passenger, quoteId, key)
			.andExpect(status().isCreated())
			.andExpect(header().string("Idempotent-Replayed", "true")));
		assertThat(second).isEqualTo(first);
		assertThat(api.seats(ride)).containsExactly(1, 1, 0, 0);
		refused(api.send(passenger, post("/v1/bookings"), booking(quoteId, "CASH")), 400, "IDEMPOTENCY_KEY_REQUIRED");
	}

	@Test
	void aQuoteIsPersonalAndForOneBooking() throws Exception {
		String quoteId = api.quoted(passenger, ride, 0, 2, 1);
		refused(api.book(api.passenger(), quoteId), 404, "NOT_FOUND");
		refused(api.book(passenger, UUID.randomUUID().toString()), 404, "NOT_FOUND");

		UUID id = UUID.fromString(read(api.book(passenger, quoteId).andExpect(status().isCreated()), "$.id"));
		refused(api.book(passenger, quoteId), 409, "DUPLICATE_ACTIVE_BOOKING");
		api.cancel(passenger, id, api.token(passenger, id)).andExpect(status().isOk());
		refused(api.book(passenger, quoteId), 409, "QUOTE_EXPIRED");

		String old = api.quoted(passenger, ride, 0, 2, 1);
		db.execute("UPDATE pricing.fare_quotes SET created_at = now() - interval '20 minutes', "
				+ "expires_at = now() - interval '1 second' WHERE id = ?::uuid", old);
		refused(api.book(passenger, old), 409, "QUOTE_EXPIRED");
		// A new quote is fine: a cancelled booking does not block the ride.
		api.booked(passenger, ride, 0, 2, 1);
		assertThat(api.seats(ride)).containsExactly(1, 1, 0, 0);
	}

	/** Fares may change between the quote and the booking; the passenger pays what they agreed to. */
	@Test
	void theQuotedFareIsCharged() throws Exception {
		String quoteId = api.quoted(passenger, ride, 0, 4, 1);
		db.execute("UPDATE pricing.fare_quotes SET fare_per_seat_minor = 777, fare_total_minor = 777, "
				+ "passenger_payable_minor = 777, commission_minor = 77 WHERE id = ?::uuid", quoteId);
		api.book(passenger, quoteId)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.fare.farePerSeat.amountMinor").value(777))
			.andExpect(jsonPath("$.fare.payable.amountMinor").value(777));
		assertThat(db.resultQuery("SELECT commission_minor::int FROM booking.bookings WHERE fare_quote_id = ?::uuid", quoteId)
			.fetchOne(0, Integer.class)).isEqualTo(77);
	}

	@Test
	void onlyCashWhereRideAndDriverTakeIt() throws Exception {
		String quoteId = api.quoted(passenger, ride, 0, 4, 1);
		for (String method : List.of("GATEWAY", "WALLET")) {
			refused(api.send(passenger, post("/v1/bookings").header("Idempotency-Key", UUID.randomUUID().toString()),
					booking(quoteId, method)), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		}
		db.execute("UPDATE ride.rides SET cash_allowed = false, digital_allowed = true WHERE id = ?", ride.id());
		refused(api.book(passenger, quoteId), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		db.execute("UPDATE ride.rides SET cash_allowed = true WHERE id = ?", ride.id());
		api.restrict(ride.driverId());
		refused(api.book(passenger, quoteId), 409, "CASH_NOT_AVAILABLE");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void theStopsMustBeServedInThisDirection() throws Exception {
		refused(api.quote(passenger, ride, 3, 1, 1), 409, "INVALID_STOPS");
		refused(api.quote(passenger, ride, 2, 2, 1), 409, "INVALID_STOPS");
		refused(api.quote(passenger, ride.id(), ride.places().getFirst(), UUID.randomUUID(), 1), 409, "INVALID_STOPS");
		String quoteId = api.quoted(passenger, ride, 1, 3, 1);
		db.execute("UPDATE ride.ride_service_locations SET pickup_enabled = false WHERE ride_id = ? AND place_id = ?",
				ride.id(), ride.places().get(1));
		refused(api.quote(passenger, ride, 1, 3, 1), 409, "INVALID_STOPS");
		refused(api.book(passenger, quoteId), 409, "INVALID_STOPS");
		api.quote(passenger, ride, 0, 1, 1).andExpect(status().isCreated());
	}

	/** Everything that can change after the quote is checked again when booking. */
	@Test
	void rideDriverVehicleDocumentsAndRouteAreCheckedAgain() throws Exception {
		notBookableAfter("RIDE_NOT_BOOKABLE",
				"UPDATE ride.rides SET status = 'IN_PROGRESS', en_route_booking_enabled = false WHERE id = ?",
				Published::id);
		notBookableAfter("BOOKING_CUTOFF_PASSED", "UPDATE ride.rides SET booking_cutoff_at = now() WHERE id = ?",
				Published::id);
		notBookableAfter("RIDE_NOT_BOOKABLE",
				"UPDATE driver.driver_profiles SET verification_status = 'SUSPENDED', "
						+ "suspension_reason = 'Unsafe' WHERE user_id = ?", Published::driverId);
		// In force today, but not on the day of the ride
		notBookableAfter("RIDE_NOT_BOOKABLE", "UPDATE driver.verification_documents SET expires_on = current_date "
				+ "WHERE uploaded_by = ? AND document_type = 'THIRD_PARTY_INSURANCE'", Published::driverId);
		notBookableAfter("RIDE_NOT_BOOKABLE", "UPDATE fleet.vehicles SET status = 'SUSPENDED', "
				+ "suspension_reason = 'Unsafe' WHERE id = ?", Published::vehicleId);
		notBookableAfter("RIDE_NOT_BOOKABLE", "UPDATE fleet.driver_vehicle_authorisations SET status = 'REVOKED', "
				+ "valid_until = current_date WHERE vehicle_id = ?", Published::vehicleId);
		notBookableAfter("RIDE_NOT_BOOKABLE", "UPDATE geo.routes SET status = 'PAUSED' WHERE id = ?", Published::routeId);
	}

	private void notBookableAfter(String code, String change, java.util.function.Function<Published, UUID> id)
			throws Exception {
		Published other = api.rides.publish(morning(3), 2);
		String quoteId = api.quoted(passenger, other, 0, 4, 1);
		assertThat(db.execute(change, id.apply(other))).as(change).isPositive();
		refused(api.quote(passenger, other, 0, 4, 1), 409, code);
		refused(api.book(passenger, quoteId), 409, code);
		assertThat(api.seats(other)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void aReadyRideIsBookableAndACancelledOneIsNot() throws Exception {
		db.execute("UPDATE ride.rides SET status = 'READY_TO_DEPART' WHERE id = ?", ride.id());
		api.booked(passenger, ride, 0, 4, 1);
		Passenger other = api.passenger();
		String quoteId = api.quoted(other, ride, 0, 4, 1);
		api.rides.cancel(ride).andExpect(status().isOk());
		refused(api.book(other, quoteId), 409, "RIDE_NOT_BOOKABLE");
		refused(api.quote(other, ride, 0, 4, 1), 409, "RIDE_NOT_BOOKABLE");
		refused(api.quote(other, UUID.randomUUID(), ride.places().get(0), ride.places().get(1), 1), 404, "NOT_FOUND");
	}

	@Test
	void driversDoNotBookTheirOwnRide() throws Exception {
		Passenger driver = new Passenger(ride.driverId(), ride.driverBearer());
		refused(api.quote(driver, ride, 0, 4, 1), 409, "RIDE_NOT_BOOKABLE");
		// Another driver is a passenger like everybody else.
		Published other = api.rides.publish(morning(2), 4);
		api.booked(new Passenger(other.driverId(), other.driverBearer()), ride, 0, 4, 1);
	}

	@Test
	void onePassengerIsOnOneRideAtATime() throws Exception {
		Published sameTime = api.rides.publish(morning(2), 4);
		String sameRide = api.quoted(passenger, ride, 3, 4, 1);
		String overlapping = api.quoted(passenger, sameTime, 1, 3, 1);
		String after = api.quoted(passenger, sameTime, 2, 4, 1);
		api.booked(passenger, ride, 0, 2, 1);
		refused(api.book(passenger, sameRide), 409, "DUPLICATE_ACTIVE_BOOKING");
		refused(api.quote(passenger, ride, 3, 4, 1), 409, "DUPLICATE_ACTIVE_BOOKING");
		refused(api.book(passenger, overlapping), 409, "OVERLAPPING_BOOKING");
		refused(api.quote(passenger, sameTime, 0, 4, 1), 409, "OVERLAPPING_BOOKING");
		// Arrives at stop 2 at the minute the other ride collects there.
		api.book(passenger, after).andExpect(status().isCreated());
	}

	@Test
	void seatsAreCountedOnTheRequestedSectionOnly() throws Exception {
		api.booked(passenger, ride, 0, 2, 3);
		Passenger group = api.passenger();
		refused(api.quote(group, ride, 1, 3, 2), 409, "SEATS_UNAVAILABLE");
		refused(api.quote(group, ride, 2, 4, 5), 409, "SEATS_UNAVAILABLE");
		refused(api.quote(group, ride, 2, 4, 0), 400, "VALIDATION_FAILED");
		api.booked(group, ride, 2, 4, 4);
		assertThat(api.seats(ride)).containsExactly(3, 3, 4, 4);

		String quoteId = api.quoted(api.passenger(), ride, 0, 1, 1);
		assertThat(quoteId).isNotNull();
	}

	@Test
	void theEndpointsNeedAPassenger() throws Exception {
		mvc.perform(get("/v1/bookings")).andExpect(status().isUnauthorized());
		mvc.perform(post("/v1/fare-quotes").contentType(MediaType.APPLICATION_JSON).content("{}"))
			.andExpect(status().isUnauthorized());
	}

	// ------------------------------------------------------------------------------------------------ reading

	@Test
	void listsAreSortedAndPaged() throws Exception {
		List<String> upcoming = new ArrayList<>();
		upcoming.add(api.booked(passenger, ride, 0, 4, 1).toString());
		for (int day = 3; day < 6; day++) {
			upcoming.add(api.booked(passenger, api.rides.publish(morning(day), 2), 0, 4, 1).toString());
		}
		UUID cancelled = api.booked(passenger, api.rides.publish(morning(7), 2), 0, 4, 1);
		api.cancel(passenger, cancelled, api.token(passenger, cancelled)).andExpect(status().isOk());
		// Should have arrived two days ago, but it has not ended: the passenger must still find it
		UUID late = api.booked(passenger, api.rides.publish(morning(6), 2), 0, 4, 1);
		db.execute("UPDATE booking.bookings SET pickup_at = pickup_at - interval '8 days', "
				+ "dropoff_at = dropoff_at - interval '8 days' WHERE id = ?", late);
		upcoming.addFirst(late.toString());

		List<String> seen = new ArrayList<>();
		String cursor = "";
		do {
			String page = body(api.send(passenger, get("/v1/bookings?limit=3" + cursor), "").andExpect(status().isOk()));
			seen.addAll(JsonPath.<List<String>>read(page, "$.items[*].id"));
			cursor = page.contains("nextCursor") ? "&cursor=" + JsonPath.read(page, "$.nextCursor") : null;
		}
		while (cursor != null);
		assertThat(seen).isEqualTo(upcoming);
		String past = body(api.send(passenger, get("/v1/bookings?scope=past"), "").andExpect(status().isOk()));
		assertThat(JsonPath.<List<String>>read(past, "$.items[*].id")).containsExactly(cancelled.toString());
		api.send(api.passenger(), get("/v1/bookings"), "").andExpect(jsonPath("$.items.length()").value(0));
		refused(api.send(passenger, get("/v1/bookings?scope=all"), ""), 400, "VALIDATION_FAILED");
		refused(api.send(passenger, get("/v1/bookings?cursor=abc"), ""), 400, "VALIDATION_FAILED");
	}

	@Test
	void somebodyElsesBookingDoesNotExist() throws Exception {
		UUID id = api.booked(passenger, ride, 0, 4, 1);
		Passenger other = api.passenger();
		String token = api.token(passenger, id);
		refused(api.view(other, id), 404, "NOT_FOUND");
		refused(api.preview(other, id), 404, "NOT_FOUND");
		refused(api.cancel(other, id, token), 404, "NOT_FOUND");
		refused(api.view(passenger, UUID.randomUUID()), 404, "NOT_FOUND");
		assertThat(api.storedStatus(id)).isEqualTo("CONFIRMED");
	}

	// ------------------------------------------------------------------------------------------------ cancelling

	@Test
	void cancellingInTimeIsFreeAndGivesTheSeatsBack() throws Exception {
		UUID id = api.booked(passenger, ride, 1, 4, 2);
		String preview = body(api.preview(passenger, id)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fee.amountMinor").value(0))
			.andExpect(jsonPath("$.refund.amountMinor").value(0))
			.andExpect(jsonPath("$.countsAgainstPassenger").value(false))
			.andExpect(jsonPath("$.freeUntil").value(ride.departureAt().minusSeconds(3600).toString())));
		api.cancel(passenger, id, JsonPath.read(preview, "$.previewToken"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("CANCELLED"))
			.andExpect(jsonPath("$.cancelledBy").value("PASSENGER"))
			.andExpect(jsonPath("$.cancelReason").value("Plans changed"))
			.andExpect(jsonPath("$.cancelledAt").isNotEmpty())
			.andExpect(jsonPath("$.cancellable").value(false))
			.andExpect(jsonPath("$.boarding").doesNotExist());
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		assertThat(api.history(id)).containsExactly("null>CONFIRMED PASSENGER -",
				"CONFIRMED>CANCELLED PASSENGER Plans changed");
		await(() -> events.cancelled(id).size() == 1);
		assertThat(events.cancelled(id).getFirst().reasonCode()).isEqualTo("PASSENGER_CANCELLED");
		refused(api.preview(passenger, id), 409, "INVALID_STATE");
		refused(api.cancel(passenger, id, JsonPath.read(preview, "$.previewToken")), 409, "INVALID_STATE");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		assertThat(rideBookings.hasBooking(ride.id(), passenger.id())).isTrue();
	}

	@Test
	void aBookingKeepsThePolicyItWasMadeWith() throws Exception {
		Published ride = api.rides.publish(morning(6), 3);
		UUID before = api.booked(passenger, ride, 0, 4, 1);
		Passenger other = api.passenger();
		try {
			new RuleChanges(mvc, db, tokens).change("cancellation", 1, Map.of("freeUntilMinutes", 20, "feePercent", 0));
			UUID after = api.booked(other, ride, 0, 4, 1);
			Instant pickup = morning(6);
			api.preview(passenger, before)
				.andExpect(jsonPath("$.freeUntil").value(pickup.minusSeconds(60 * 60).toString()));
			api.preview(other, after).andExpect(jsonPath("$.freeUntil").value(pickup.minusSeconds(20 * 60).toString()));
			assertThat(db.fetchValue("SELECT policy_versions -> 'cancellation' ->> 'version' FROM booking.bookings "
					+ "WHERE id = ?", after)).isEqualTo("2");
		}
		finally {
			RuleChanges.forget(db);
		}
	}

	@Test
	void aLateCashCancellationCostsNothingButCounts() throws Exception {
		Published soon = api.rides.publish(Instant.now().plus(Duration.ofMinutes(40)), 2);
		UUID id = api.booked(passenger, soon, 0, 4, 1);
		api.preview(passenger, id)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.fee.amountMinor").value(0))
			.andExpect(jsonPath("$.freeUntil").doesNotExist())
			.andExpect(jsonPath("$.countsAgainstPassenger").value(true));
		api.cancel(passenger, id, api.token(passenger, id)).andExpect(status().isOk());
	}

	@Test
	void theTokenMustBeOfThisBookingAndStillTrue() throws Exception {
		UUID id = api.booked(passenger, ride, 0, 4, 1);
		UUID other = api.booked(passenger, api.rides.publish(morning(3), 2), 0, 4, 1);
		refused(api.cancel(passenger, id, "nonsense"), 409, "QUOTE_CHANGED");
		refused(api.cancel(passenger, id, api.token(passenger, other)), 409, "QUOTE_CHANGED");
		String shownAsFree = api.token(passenger, id);
		db.execute("UPDATE ride.rides SET departure_at = now() + interval '30 minutes', "
				+ "booking_cutoff_at = now() WHERE id = ?", ride.id());
		refused(api.cancel(passenger, id, shownAsFree), 409, "QUOTE_CHANGED");
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);
		api.cancel(passenger, id, api.token(passenger, id)).andExpect(status().isOk());
	}

	@Test
	void aStartedRideCannotBeCancelledByThePassenger() throws Exception {
		UUID id = api.booked(passenger, ride, 0, 4, 1);
		String token = api.token(passenger, id);
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS' WHERE id = ?", ride.id());
		api.view(passenger, id).andExpect(jsonPath("$.cancellable").value(false));
		refused(api.preview(passenger, id), 409, "INVALID_STATE");
		refused(api.cancel(passenger, id, token), 409, "INVALID_STATE");
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);
	}

	// ------------------------------------------------------------------------------------------------ ride cancelled

	@Test
	void aRideCancelledByItsDriverCancelsItsBookingsOnce() throws Exception {
		UUID first = api.booked(passenger, ride, 0, 2, 1);
		UUID second = api.booked(api.passenger(), ride, 1, 4, 2);
		Passenger gone = api.passenger();
		UUID cancelledBefore = api.booked(gone, ride, 0, 1, 1);
		api.cancel(gone, cancelledBefore, api.token(gone, cancelledBefore)).andExpect(status().isOk());

		api.rides.cancel(ride).andExpect(status().isOk());
		await(() -> "CANCELLED".equals(api.storedStatus(first)) && "CANCELLED".equals(api.storedStatus(second)));
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		api.view(passenger, first)
			.andExpect(jsonPath("$.cancelledBy").value("DRIVER"))
			.andExpect(jsonPath("$.cancelReason").value("DRIVER_CANCELLED"))
			.andExpect(jsonPath("$.ride.status").value("CANCELLED"));
		assertThat(api.history(first)).containsExactly("null>CONFIRMED PASSENGER -",
				"CONFIRMED>CANCELLED DRIVER DRIVER_CANCELLED");
		assertThat(api.history(cancelledBefore)).hasSize(2);
		await(() -> events.cancelled(first).size() == 1 && events.cancelled(second).size() == 1);

		// The outbox may deliver again, with the same event id or, after a repair, with a new one.
		tx.executeWithoutResult(status -> publisher.publishEvent(new RideCancelled(UUID.randomUUID(), ride.id(),
				ride.driverId(), RideStatus.PUBLISHED, "DRIVER_CANCELLED", Instant.now())));
		Thread.sleep(500);
		assertThat(api.history(first)).hasSize(2);
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	@Test
	void aSuspendedDriverIsNotNamedAsTheReason() throws Exception {
		UUID id = api.booked(passenger, ride, 0, 4, 1);
		mvc.perform(post("/admin/v1/drivers/" + ride.driverId() + "/suspend")
			.header(HttpHeaders.AUTHORIZATION, new StaffTokens(db, tokens).staffToken("VERIFICATION_OFFICER"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"reason\":\"Safety report\"}")).andExpect(status().isOk());
		await(() -> "CANCELLED".equals(api.storedStatus(id)));
		api.view(passenger, id)
			.andExpect(jsonPath("$.cancelledBy").value("SYSTEM"))
			.andExpect(jsonPath("$.cancelReason").value("RIDE_CANCELLED"));
		assertThat(api.history(id)).last().isEqualTo("CONFIRMED>CANCELLED SYSTEM DRIVER_SUSPENDED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	// ------------------------------------------------------------------------------------------------ expiry

	@Test
	void holdsAndUnansweredRequestsExpireOnce() throws Exception {
		UUID unpaid = api.booked(passenger, ride, 0, 2, 1);
		api.hold(unpaid, Duration.ofSeconds(-61));
		UUID unanswered = api.booked(api.passenger(), ride, 1, 4, 1);
		db.execute("UPDATE booking.bookings SET status = 'PENDING_DRIVER_APPROVAL', confirmed_at = NULL, "
				+ "driver_response_expires_at = now() - interval '1 second' WHERE id = ?", unanswered);
		UUID waiting = api.booked(api.passenger(), ride, 0, 4, 1);
		// Until a minute after the time the payment may still be confirmed.
		api.hold(waiting, Duration.ofSeconds(-30));
		UUID confirmed = api.booked(api.passenger(), ride, 3, 4, 1);

		for (int round = 0; round < 2; round++) {
			expiry.run(BookingStatus.HELD);
			expiry.run(BookingStatus.PENDING_DRIVER_APPROVAL);
		}
		assertThat(api.storedStatus(unpaid)).isEqualTo("EXPIRED");
		assertThat(api.storedStatus(unanswered)).isEqualTo("EXPIRED");
		assertThat(api.storedStatus(waiting)).isEqualTo("HELD");
		assertThat(api.storedStatus(confirmed)).isEqualTo("CONFIRMED");
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 2);
		assertThat(api.history(unpaid)).hasSize(2).last().isEqualTo("HELD>EXPIRED SYSTEM HOLD_EXPIRED");
		assertThat(api.history(unanswered)).hasSize(2)
			.last()
			.isEqualTo("PENDING_DRIVER_APPROVAL>EXPIRED SYSTEM DRIVER_RESPONSE_EXPIRED");
		await(() -> events.expired(unpaid).size() == 1 && events.expired(unanswered).size() == 1);
		assertThat(scheduler.checkExists(JobKey.jobKey("hold-expiry", "booking"))).isTrue();
		assertThat(scheduler.checkExists(JobKey.jobKey("driver-response-expiry", "booking"))).isTrue();
	}

}
