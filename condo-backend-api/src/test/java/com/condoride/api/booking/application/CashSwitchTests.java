package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.booking.application.RepeatApi.Schedule;
import com.condoride.api.payment.application.PaymentRounds;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.ride.application.RideFixtures.Route;
import org.hamcrest.Matchers;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.RepeatApi.EVERY_DAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cash only where the platform and the driver both allow it (D-35, product requirements §16.1). */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class CashSwitchTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	RideRunsStandIn runs;

	@Autowired
	RepeatRound round;

	private RuleChanges rules;

	private RideFixtures fixtures;

	private RepeatApi repeats;

	private BookingApi api;

	private Passenger hana;

	/** The platform's version of the rule; the usual values have the first. */
	private int version;

	@BeforeEach
	void setUp() {
		rules = new RuleChanges(mvc, db, tokens);
		fixtures = new RideFixtures(mvc, db, tokens);
		repeats = new RepeatApi(mvc, db, tokens);
		api = repeats.bookings;
		hana = api.passenger();
		version = 1;
	}

	@AfterEach
	void tearDown() {
		RuleChanges.forget(db);
		PaymentRounds.online(db, false);
	}

	private void cash(boolean on) throws Exception {
		rules.change("cash", version++, Map.of("allowed", on ? 1 : 0));
	}

	private ResultActions publish(Driver driver, Route route, String methods) throws Exception {
		return fixtures.as(driver, post("/v1/driver/rides"),
				RideFixtures.with(RideFixtures.draft(driver, route, Instant.now().plus(Duration.ofHours(30)), 3),
						"\"paymentMethods\":" + methods));
	}

	private ResultActions ways(Driver driver) throws Exception {
		return fixtures.as(driver, get("/v1/driver/payment-ways"), "").andExpect(status().isOk());
	}

	@Test
	void aRideTakesCashOnlyWithBothConsents() throws Exception {
		Driver driver = fixtures.driver();
		Route route = fixtures.route();
		PaymentRounds.online(db, true);
		ways(driver).andExpect(jsonPath("$.online").value(true)).andExpect(jsonPath("$.cash").value(true));
		publish(driver, route, "[\"GATEWAY\"]").andExpect(status().isCreated())
			.andExpect(jsonPath("$.paymentMethods", Matchers.contains("GATEWAY")));

		cash(false);
		ways(driver).andExpect(jsonPath("$.online").value(true)).andExpect(jsonPath("$.cash").value(false));
		Driver other = fixtures.driver();
		UUID id = UUID.fromString(BookingApi.read(publish(other, route, "[\"CASH\",\"GATEWAY\"]")
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.paymentMethods", Matchers.contains("GATEWAY"))), "$.id"));

		// What the platform did not allow then is not a consent for later.
		cash(true);
		fixtures.as(other, get("/v1/driver/rides/" + id), "")
			.andExpect(jsonPath("$.paymentMethods", Matchers.contains("GATEWAY")));
	}

	@Test
	void nothingIsPublishedThatNobodyCouldPay() throws Exception {
		cash(false);
		refused(publish(fixtures.driver(), fixtures.route(), "[\"CASH\"]"), 400, "VALIDATION_FAILED")
			.andExpect(jsonPath("$.errors[0].field").value("paymentMethods"));
	}

	@Test
	void switchingItOffStopsNewCashBookingsAndKeepsThoseMade() throws Exception {
		Published ride = api.rides.publish(Instant.now().plus(Duration.ofHours(5)), 4);
		UUID before = api.booked(hana, ride, 0, 4, 1);
		Passenger other = api.passenger();
		String quote = api.quoted(other, ride, 0, 4, 1);

		cash(false);
		refused(api.book(other, quote), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		refused(api.quote(other, ride, 0, 4, 1), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		api.view(hana, before)
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.paymentMethod").value("CASH"));
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);

		// The driver agreed when the ride was published, and that counts again.
		cash(true);
		api.book(other, api.quoted(other, ride, 0, 4, 1)).andExpect(status().isCreated());
	}

	@Test
	void aRequestToJoinInCashIsNotAcceptedAfterwards() throws Exception {
		OnTheWay way = new OnTheWay(api, runs);
		Published ride = way.underWay(4);
		UUID asked = api.booked(hana, ride, 1, 4, 1);
		cash(false);
		refused(way.accept(ride, asked), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		assertThat(api.storedStatus(asked)).isEqualTo("PENDING_DRIVER_APPROVAL");
		way.reject(ride, asked).andExpect(status().isOk());
	}

	/** They cannot be paid online yet. */
	@Test
	void repeatingBookingsNeedCash() throws Exception {
		Schedule schedule = repeats.schedule(1, 3);
		UUID id = repeats.repeated(hana, schedule, EVERY_DAY);
		Passenger other = api.passenger();
		long price = repeats.price(other, schedule, 1);
		UUID ride = repeats.ride(schedule, 0).id();
		repeatable(other, ride, true);

		cash(false);
		repeatable(other, ride, false);
		refused(repeats.preview(other, schedule, ride, 1, null), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		refused(repeats.create(other, RepeatApi.request(schedule, 1, EVERY_DAY, "07:00", price)), 409,
				"PAYMENT_METHOD_NOT_ALLOWED");

		PaymentRounds.online(db, true);
		repeats.extend(schedule, 2);
		round.tend(id);
		assertThat(repeats.states(hana, id)).containsExactly("BOOKED", "MISSED CASH_NOT_AVAILABLE");

		cash(true);
		round.tend(id);
		assertThat(repeats.states(hana, id)).containsExactly("BOOKED", "BOOKED");
	}

	private void repeatable(Passenger passenger, UUID rideId, boolean expected) throws Exception {
		api.send(passenger, get("/v1/rides/" + rideId), "")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.repeatable").value(expected));
	}

}
