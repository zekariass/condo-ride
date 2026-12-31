package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.ride.application.PublishedRides.Published;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.outcome;
import static com.condoride.api.booking.application.BookingApi.read;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.OnTheWay.about;
import static com.condoride.api.booking.application.OnTheWay.event;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Pickup from the passenger's block (technical design §8.7). */
@IntegrationTest
class BlockPickupTests {

	private static final int SURCHARGE = 1000;

	/** 220 m north of the first stop. */
	private static final String NEAR = block("Site 2, Blk 14", 9.012);

	/** More than a kilometre away. */
	private static final String FAR = block("Site 9, Blk 1", 9.02);

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	List<PersonalData> personalData;

	private BookingApi api;

	private OnTheWay way;

	private Passenger hana;

	@BeforeEach
	void setUp() {
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, null);
		hana = api.passenger();
	}

	@Test
	void itCostsOnceOnTopOfTheFareAndTheDriverComesEarlier() throws Exception {
		Published ride = offered(4);
		long fare = ((Number) read(api.quote(hana, ride, 0, 4, 2).andExpect(status().isCreated())
			.andExpect(jsonPath("$.pickupSurcharge.amountMinor").value(0))
			.andExpect(jsonPath("$.pickupAt").value(ride.departureAt().toString())), "$.total.amountMinor")).longValue();
		Instant atBlock = ride.departureAt().minus(4, ChronoUnit.MINUTES);
		quote(hana, ride, 0, NEAR, 2).andExpect(status().isCreated())
			.andExpect(jsonPath("$.total.amountMinor").value(fare))
			.andExpect(jsonPath("$.pickupSurcharge.amountMinor").value(SURCHARGE))
			.andExpect(jsonPath("$.payable.amountMinor").value(fare + SURCHARGE))
			.andExpect(jsonPath("$.pickupAt").value(atBlock.toString()));

		UUID booking = booked(hana, ride, 2);
		api.view(hana, booking)
			.andExpect(jsonPath("$.blockPickup.label").value("Site 2, Blk 14"))
			.andExpect(jsonPath("$.blockPickup.location.lat").value(9.012))
			.andExpect(jsonPath("$.pickup.placeId").value(ride.places().getFirst().toString()))
			.andExpect(jsonPath("$.pickup.at").value(atBlock.toString()))
			.andExpect(jsonPath("$.fare.total.amountMinor").value(fare))
			.andExpect(jsonPath("$.fare.pickupSurcharge.amountMinor").value(SURCHARGE))
			.andExpect(jsonPath("$.fare.payable.amountMinor").value(fare + SURCHARGE))
			.andExpect(jsonPath("$.walkMinutes").doesNotExist());
		UUID other = api.booked(api.passenger(), ride, 0, 4, 2);
		assertThat(commission(booking)).as("nothing from the surcharge").isPositive().isEqualTo(commission(other));

		way.manifest(ride)
			.andExpect(jsonPath("$.passengers[?(@.bookingId=='" + booking + "')].blockPickup.label").value("Site 2, Blk 14"))
			.andExpect(jsonPath("$.passengers[?(@.bookingId=='" + booking + "')].pickupAt").value(atBlock.toString()))
			.andExpect(jsonPath("$.passengers[?(@.bookingId=='" + other + "')].blockPickup").isEmpty());
	}

	@Test
	void onlyWhereTheDriverOffersItAndNotTooFarFromTheStop() throws Exception {
		Published stopsOnly = api.rides.publish(api.rides.morning(1), 3);
		details(stopsOnly).andExpect(jsonPath("$.blockPickup").doesNotExist());
		refused(quote(hana, stopsOnly, 0, NEAR, 1), 409, "BLOCK_PICKUP_NOT_AVAILABLE");

		Published ride = offered(3);
		details(ride).andExpect(jsonPath("$.blockPickup.surcharge.amountMinor").value(SURCHARGE))
			.andExpect(jsonPath("$.blockPickup.maxDistanceMetres").value(500))
			.andExpect(jsonPath("$.blockPickup.minutesBefore").value(4));
		refused(quote(hana, ride, 0, FAR, 1), 409, "BLOCK_PICKUP_NOT_AVAILABLE");
		refused(quote(hana, ride, 1, NEAR, 1), 409, "BLOCK_PICKUP_NOT_AVAILABLE");
		quote(hana, ride, 0, block(" ", 9.012), 1).andExpect(status().isBadRequest());
		quote(hana, ride, 0, block("x".repeat(41), 9.012), 1).andExpect(status().isBadRequest());
	}

	@Test
	void theBookingSaysTheSameAsItsQuote() throws Exception {
		Published ride = offered(3);
		String withBlock = read(quote(hana, ride, 0, NEAR, 1).andExpect(status().isCreated()), "$.quoteId");
		api.book(hana, withBlock).andExpect(status().isBadRequest());
		String without = api.quoted(hana, ride, 0, 4, 1);
		book(hana, without, NEAR).andExpect(status().isBadRequest());
		// Another place than the one that was asked for is checked again.
		refused(book(hana, withBlock, FAR), 409, "BLOCK_PICKUP_NOT_AVAILABLE");
		book(hana, withBlock, NEAR).andExpect(status().isCreated());
	}

	@Test
	void aDriverCollectsTwoAtMost() throws Exception {
		Published ride = offered(4);
		UUID first = booked(hana, ride, 1);
		List<Callable<String>> tasks = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			Passenger passenger = api.passenger();
			String quote = read(quote(passenger, ride, 0, NEAR, 1).andExpect(status().isCreated()), "$.quoteId");
			tasks.add(() -> outcome(book(passenger, quote, NEAR)));
		}
		assertThat(together(tasks)).containsExactlyInAnyOrder("201", "409 BLOCK_PICKUP_NOT_AVAILABLE",
				"409 BLOCK_PICKUP_NOT_AVAILABLE");
		details(ride).andExpect(jsonPath("$.bookable").value(true)).andExpect(jsonPath("$.blockPickup").doesNotExist());

		api.cancel(hana, first, api.token(hana, first)).andExpect(status().isOk());
		details(ride).andExpect(jsonPath("$.blockPickup").exists());
	}

	@Test
	void staffChangeTheAmountAndSwitchItOff() throws Exception {
		Published ride = offered(3);
		String before = read(quote(hana, ride, 0, NEAR, 1).andExpect(status().isCreated()), "$.quoteId");
		RuleChanges rules = new RuleChanges(mvc, db, tokens);
		try {
			rules.change("block_pickup", 1, Map.of("allowed", 1, "surchargeBirr", 15, "maxDistanceMetres", 100, "maxPerRide", 1,
					"detourMinutes", 6));
			details(ride).andExpect(jsonPath("$.blockPickup.surcharge.amountMinor").value(1500))
				.andExpect(jsonPath("$.blockPickup.minutesBefore").value(6));
			api.send(OnTheWay.driver(ride), get("/v1/driver/block-pickup"), "")
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.allowed").value(true))
				.andExpect(jsonPath("$.surcharge.amountMinor").value(1500))
				.andExpect(jsonPath("$.maxDistanceMetres").value(100))
				.andExpect(jsonPath("$.maxPerRide").value(1));
			refused(quote(hana, ride, 0, NEAR, 1), 409, "BLOCK_PICKUP_NOT_AVAILABLE");
			rules.change("block_pickup", 2, Map.of("allowed", 1, "surchargeBirr", 15, "maxDistanceMetres", 500, "maxPerRide", 1,
					"detourMinutes", 6));
			// The passenger pays what the quote says.
			book(hana, before, NEAR).andExpect(status().isCreated())
				.andExpect(jsonPath("$.fare.pickupSurcharge.amountMinor").value(SURCHARGE));
			rules.change("block_pickup", 3, Map.of("allowed", 0, "surchargeBirr", 15, "maxDistanceMetres", 500, "maxPerRide", 4,
					"detourMinutes", 6));
			details(ride).andExpect(jsonPath("$.blockPickup").doesNotExist());
		}
		finally {
			RuleChanges.forget(db);
		}
	}

	@Test
	void whoJoinsOnTheWayGetsOnAtAStop() throws Exception {
		Published ride = way.today(3);
		offer(ride);
		way.shouldHaveLeft(ride, Duration.ofMinutes(5));
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = now() WHERE id = ?", ride.id());
		details(ride).andExpect(jsonPath("$.blockPickup").doesNotExist());
		assertThat(outcome(quote(hana, ride, 2, NEAR, 1))).startsWith("409");
	}

	@Test
	void theDriverKeepsAllOfItAndForgetsTheBlock() throws Exception {
		Published ride = way.today(2);
		offer(ride);
		UUID booking = booked(hana, ride, 1);
		way.shouldHaveLeft(ride, Duration.ofMinutes(5));
		api.send(OnTheWay.driver(ride), post("/v1/driver/rides/" + ride.id() + "/ready")
			.header("Idempotency-Key", UUID.randomUUID().toString()), "{}").andExpect(status().isOk());
		String pin = read(api.view(hana, booking), "$.boarding.pin");
		assertThat(way.result(ride, OnTheWay.board(booking, "PIN", pin))).isEqualTo("APPLIED");
		api.send(OnTheWay.driver(ride), post("/v1/driver/rides/" + ride.id() + "/start")
			.header("Idempotency-Key", UUID.randomUUID().toString()), "{}").andExpect(status().isOk());
		long payable = way.payable(booking);
		assertThat(way.results(ride, OnTheWay.paid(booking, payable - SURCHARGE), OnTheWay.paid(booking, payable),
				event("DROPPED_OFF", about(booking))))
			.containsExactly("REJECTED CASH_AMOUNT_MISMATCH", "APPLIED", "APPLIED");
		long commission = commission(booking);
		way.complete(ride)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.earnings.cashFares.amountMinor").value(payable - SURCHARGE))
			.andExpect(jsonPath("$.earnings.pickupSurcharges.amountMinor").value(SURCHARGE))
			.andExpect(jsonPath("$.earnings.commission.amountMinor").value(commission))
			.andExpect(jsonPath("$.earnings.net.amountMinor").value(payable - commission))
			.andExpect(jsonPath("$.commissionStatus.totalOwed.amountMinor").value(commission));
		api.send(OnTheWay.driver(ride), get("/v1/driver/earnings?period=MONTH"), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pickupSurcharges.amountMinor").value(SURCHARGE))
			.andExpect(jsonPath("$.net.amountMinor").value(payable - commission));

		way.manifest(ride).andExpect(jsonPath("$.passengers.length()").value(1))
			.andExpect(jsonPath("$.passengers[0].blockPickup").doesNotExist());
		api.view(hana, booking).andExpect(jsonPath("$.blockPickup.label").value("Site 2, Blk 14"));
	}

	@Test
	void anErasedPassengerLeavesNoBlockBehind() throws Exception {
		UUID booking = booked(hana, offered(2), 1);
		personalData.stream()
			.filter(data -> data.getClass().getSimpleName().startsWith("BookingPersonalData"))
			.forEach(data -> data.erase(hana.id(), Instant.now()));
		assertThat(db.fetchValue("SELECT count(*) FROM booking.bookings WHERE id = ? AND block_label IS NULL "
				+ "AND block_location IS NULL AND pickup_surcharge_minor = ?", booking, SURCHARGE))
			.isEqualTo(1L);
	}

	@Test
	void theNextWalkToAStopIsRemindedOfAsBefore() throws Exception {
		UUID walked = api.booked(hana, api.rides.publish(api.rides.morning(1), 2), 0, 4, 1);
		db.execute("UPDATE booking.bookings SET walk_minutes = 7 WHERE id = ?", walked);
		booked(hana, offered(2, 2), 1);
		UUID next = api.booked(hana, api.rides.publish(api.rides.morning(3), 2), 0, 4, 1);
		api.view(hana, next).andExpect(jsonPath("$.walkMinutes").value(7));
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private Published offered(int seats) throws Exception {
		return offered(seats, 1);
	}

	private Published offered(int seats, int daysAhead) throws Exception {
		Published ride = api.rides.publish(api.rides.morning(daysAhead), seats);
		offer(ride);
		return ride;
	}

	private void offer(Published ride) {
		db.execute("UPDATE ride.rides SET block_pickup_enabled = true WHERE id = ?", ride.id());
	}

	private static String block(String label, double lat) {
		return "{\"label\":\"%s\",\"location\":{\"lat\":%s,\"lng\":38.7}}".formatted(label, lat);
	}

	private ResultActions quote(Passenger passenger, Published ride, int from, String block, int seats) throws Exception {
		return api.send(passenger, post("/v1/fare-quotes"), """
				{"rideId":"%s","pickupPlaceId":"%s","dropoffPlaceId":"%s","seats":%d,"blockPickup":%s}""".formatted(ride.id(),
				ride.places().get(from), ride.places().get(4), seats, block));
	}

	private ResultActions book(Passenger passenger, String quoteId, String block) throws Exception {
		return api.send(passenger, post("/v1/bookings").header("Idempotency-Key", UUID.randomUUID().toString()), """
				{"fareQuoteId":"%s","paymentMethod":"CASH","source":"BROWSE","blockPickup":%s}""".formatted(quoteId, block));
	}

	private UUID booked(Passenger passenger, Published ride, int seats) throws Exception {
		String quote = read(quote(passenger, ride, 0, NEAR, seats).andExpect(status().isCreated()), "$.quoteId");
		return UUID.fromString(read(book(passenger, quote, NEAR).andExpect(status().isCreated()), "$.id"));
	}

	private ResultActions details(Published ride) throws Exception {
		return api.send(api.passenger(), get("/v1/rides/" + ride.id()), "").andExpect(status().isOk());
	}

	private long commission(UUID booking) {
		return db.resultQuery("SELECT commission_minor FROM booking.bookings WHERE id = ?", booking).fetchOne(0, Long.class);
	}

}
