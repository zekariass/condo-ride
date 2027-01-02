package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.BookingApi.Passenger;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.payment.application.PaymentProvider.Outcome;
import com.condoride.api.payment.application.PaymentProvider.ProviderUnavailableException;
import com.condoride.api.payment.application.PaymentProvider.Verification;
import com.condoride.api.payment.application.PaymentRounds;
import com.condoride.api.payment.infrastructure.TestPaymentProvider;
import com.condoride.api.platform.realtime.Realtime.UserQueue;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.PublishedRides.Published;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.booking.application.BookingApi.await;
import static com.condoride.api.booking.application.BookingApi.body;
import static com.condoride.api.booking.application.BookingApi.booking;
import static com.condoride.api.booking.application.BookingApi.refused;
import static com.condoride.api.booking.application.BookingApi.together;
import static com.condoride.api.booking.application.OnTheWay.about;
import static com.condoride.api.booking.application.OnTheWay.board;
import static com.condoride.api.booking.application.OnTheWay.event;
import static com.condoride.api.booking.application.OnTheWay.location;
import static com.condoride.api.booking.application.OnTheWay.paid;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Passengers pay online, with a provider that this server plays (technical design §8.2, §8.3, payments document §6). */
@IntegrationTest
@Import({ RideRunsStandIn.class, RealtimeStandIn.class })
class PayingOnlineTests {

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
	HoldExpiry expiry;

	@Autowired
	TestPaymentProvider provider;

	@Autowired
	ApplicationContext context;

	private PaymentRounds rounds;

	private StoredMessages messages;

	private BookingApi api;

	private OnTheWay way;

	private Passenger hana;

	/** 4 seats, 5 stops, in five hours. */
	private Published ride;

	@BeforeEach
	void setUp() throws Exception {
		rounds = new PaymentRounds(context);
		PaymentRounds.online(db, true);
		messages = new StoredMessages(db);
		api = new BookingApi(mvc, db, tokens);
		way = new OnTheWay(api, runs);
		hana = api.passenger();
		ride = api.rides.publish(Instant.now().plus(Duration.ofHours(5)), 4);
	}

	@AfterEach
	void tearDown() {
		provider.trouble(null);
		PaymentRounds.online(db, false);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private ResultActions bookOnline(Passenger passenger, Published ride, int from, int to, int seats) throws Exception {
		return api.send(passenger, post("/v1/bookings").header("Idempotency-Key", UUID.randomUUID().toString()),
				booking(api.quoted(passenger, ride, from, to, seats), "GATEWAY"));
	}

	private UUID held(Passenger passenger, Published ride, int from, int to, int seats) throws Exception {
		return UUID.fromString(JsonPath.read(body(bookOnline(passenger, ride, from, to, seats)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("HELD"))), "$.id"));
	}

	private ResultActions start(Passenger passenger, UUID booking) throws Exception {
		return api.send(passenger, post("/v1/bookings/" + booking + "/payments").header("Idempotency-Key",
				UUID.randomUUID().toString()), "");
	}

	private UUID started(Passenger passenger, UUID booking) throws Exception {
		return UUID.fromString(JsonPath.read(body(start(passenger, booking).andExpect(status().isCreated())), "$.id"));
	}

	private void money(UUID payment) {
		provider.pay(reference(payment));
		rounds.check(payment);
	}

	private UUID bookedOnline(Passenger passenger, Published ride, int from, int to, int seats) throws Exception {
		UUID booking = held(passenger, ride, from, to, seats);
		money(started(passenger, booking));
		assertThat(api.storedStatus(booking)).isEqualTo("CONFIRMED");
		return booking;
	}

	private String reference(UUID payment) {
		return db.resultQuery("SELECT reference FROM payment.payment_intents WHERE id = ?", payment)
			.fetchOne(0, String.class);
	}

	/** As if the time to pay had been over for more than a minute. */
	private void timeIsOver(UUID booking) {
		db.execute("UPDATE booking.bookings SET hold_expires_at = now() - interval '61 seconds' WHERE id = ?", booking);
		expiry.run(BookingStatus.HELD);
		assertThat(api.storedStatus(booking)).isEqualTo("EXPIRED");
	}

	/** {@code PAID_TOO_LATE 4500} */
	private List<String> refunds(UUID booking) {
		return db.resultQuery("SELECT r.reason || ' ' || r.amount_minor FROM payment.refunds r JOIN payment.payment_intents p "
				+ "ON p.id = r.payment_intent_id WHERE p.subject_id = ? ORDER BY r.created_at, r.id", booking)
			.fetch(0, String.class);
	}

	/** What the books hold for this booking: always what was paid less what goes back, until the ride is settled. */
	private long inTheBooks(UUID booking) {
		return db.resultQuery("SELECT coalesce(sum(CASE p.direction WHEN 'CREDIT' THEN p.amount_minor ELSE -p.amount_minor END), "
				+ "0)::bigint FROM ledger.ledger_postings p JOIN ledger.ledger_accounts a ON a.id = p.account_id "
				+ "WHERE a.code = '2110' AND p.sub_ref_id = ?", booking).fetchOne(0, Long.class);
	}

	private String paymentStatus(UUID booking) {
		return db.resultQuery("SELECT payment_status FROM booking.bookings WHERE id = ?", booking).fetchOne(0, String.class);
	}

	private long minor(String column, UUID booking) {
		return db.resultQuery("SELECT " + column + " FROM booking.bookings WHERE id = ?", booking).fetchOne(0, Long.class);
	}

	// ------------------------------------------------------------------------------------------------ paying

	@Test
	void theSeatIsHeldUntilThePaymentIsConfirmed() throws Exception {
		Instant before = Instant.now();
		UUID id = held(hana, ride, 0, 4, 2);
		assertThat(api.seats(ride)).containsExactly(2, 2, 2, 2);
		String view = body(api.view(hana, id)
			.andExpect(jsonPath("$.paymentStatus").value("PENDING"))
			.andExpect(jsonPath("$.cancellable").value(true))
			.andExpect(jsonPath("$.boarding").doesNotExist())
			.andExpect(jsonPath("$.ride.vehicle.plate").doesNotExist()));
		assertThat(Instant.parse(JsonPath.read(view, "$.holdExpiresAt"))).isBetween(before.plusSeconds(599),
				Instant.now().plusSeconds(601));
		way.manifest(ride).andExpect(jsonPath("$.passengers.length()").value(0));
		assertThat(messages.to(hana.id())).isEmpty();

		UUID payment = started(hana, id);
		start(hana, id).andExpect(status().isCreated())
			.andExpect(jsonPath("$.id").value(payment.toString()))
			.andExpect(jsonPath("$.purpose").value("BOOKING"))
			.andExpect(jsonPath("$.amount.amountMinor").value(way.payable(id)))
			.andExpect(jsonPath("$.checkoutUrl").isNotEmpty())
			.andExpect(jsonPath("$.expiresAt").value(JsonPath.<String>read(view, "$.holdExpiresAt")));
		rounds.check(payment);
		assertThat(api.storedStatus(id)).isEqualTo("HELD");

		money(payment);
		api.view(hana, id)
			.andExpect(jsonPath("$.status").value("CONFIRMED"))
			.andExpect(jsonPath("$.paymentStatus").value("PAID"))
			.andExpect(jsonPath("$.holdExpiresAt").doesNotExist())
			.andExpect(jsonPath("$.refund").doesNotExist())
			.andExpect(jsonPath("$.boarding.pin").isNotEmpty());
		assertThat(api.history(id)).last().isEqualTo("HELD>CONFIRMED PASSENGER -");
		assertThat(messages.to(hana.id())).containsExactly("BOOKING_CONFIRMED");
		way.manifest(ride).andExpect(jsonPath("$.passengers.length()").value(1));
		assertThat(inTheBooks(id)).isEqualTo(way.payable(id));
		refused(start(hana, id), 409, "BOOKING_NOT_HELD");
	}

	@Test
	void nobodyPaysOnlineWhileItIsSwitchedOff() throws Exception {
		String quote = api.quoted(hana, ride, 0, 4, 1);
		PaymentRounds.online(db, false);
		refused(api.send(hana, post("/v1/bookings").header("Idempotency-Key", UUID.randomUUID().toString()),
				booking(quote, "GATEWAY")), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
	}

	/** The driver owes too much commission for cash, and that is no reason to lose passengers who pay online. */
	@Test
	void onlineNeedsNeitherCashNorADriverWhoMayTakeIt() throws Exception {
		api.restrict(ride.driverId());
		bookedOnline(hana, ride, 0, 4, 1);
		db.execute("UPDATE ride.rides SET cash_allowed = false WHERE id = ?", ride.id());
		Passenger other = api.passenger();
		String quote = api.quoted(other, ride, 0, 4, 1);
		refused(api.book(other, quote), 409, "PAYMENT_METHOD_NOT_ALLOWED");
		bookedOnline(other, ride, 0, 4, 1);
	}

	@Test
	void aFailedPaymentCanBeRepeatedWhileTheSeatIsHeld() throws Exception {
		UUID id = held(hana, ride, 0, 4, 1);
		provider.trouble(new ProviderUnavailableException("down"));
		refused(start(hana, id), 503, "PROVIDER_UNAVAILABLE");
		provider.trouble(null);
		UUID failed = started(hana, id);
		provider.answer(reference(failed), Verification.of(Outcome.FAILED));
		rounds.check(failed);
		assertThat(api.storedStatus(id)).isEqualTo("HELD");

		UUID second = started(hana, id);
		assertThat(second).isNotEqualTo(failed);
		money(second);
		assertThat(api.storedStatus(id)).isEqualTo("CONFIRMED");
		// The bank took the first one after all.
		money(failed);
		assertThat(refunds(id)).containsExactly("PAID_TWICE " + way.payable(id));
		assertThat(paymentStatus(id)).isEqualTo("PAID");
		assertThat(inTheBooks(id)).isEqualTo(way.payable(id));
		assertThat(messages.to(hana.id())).containsExactlyInAnyOrder("BOOKING_CONFIRMED", "MONEY_BACK");
	}

	// ------------------------------------------------------------------------------------------------ too late

	@Test
	void withoutMoneyTheSeatIsFreeAgain() throws Exception {
		UUID id = held(hana, ride, 0, 4, 1);
		started(hana, id);
		timeIsOver(id);
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		assertThat(messages.to(hana.id())).containsExactly("SEAT_NOT_PAID");
		refused(start(hana, id), 409, "HOLD_EXPIRED");
		api.view(hana, id)
			.andExpect(jsonPath("$.paymentStatus").value("FAILED"))
			.andExpect(jsonPath("$.refund").doesNotExist());
		held(hana, ride, 0, 4, 1);
	}

	@Test
	void nobodyStartsToPayInTheLastMinuteThatIsKeptForPaymentsUnderWay() throws Exception {
		UUID id = held(hana, ride, 0, 4, 1);
		db.execute("UPDATE booking.bookings SET hold_expires_at = now() - interval '5 seconds' WHERE id = ?", id);
		refused(start(hana, id), 409, "HOLD_EXPIRED");
		expiry.run(BookingStatus.HELD);
		assertThat(api.storedStatus(id)).isEqualTo("HELD");
	}

	@Test
	void lateMoneyStillBooksASeatThatIsFree() throws Exception {
		UUID id = held(hana, ride, 0, 4, 2);
		UUID payment = started(hana, id);
		timeIsOver(id);
		money(payment);
		assertThat(api.storedStatus(id)).isEqualTo("CONFIRMED");
		assertThat(api.history(id)).last().isEqualTo("EXPIRED>CONFIRMED PASSENGER PAID_LATE");
		assertThat(api.seats(ride)).containsExactly(2, 2, 2, 2);
		assertThat(refunds(id)).isEmpty();
		assertThat(inTheBooks(id)).isEqualTo(way.payable(id));
		assertThat(messages.to(hana.id())).containsExactly("SEAT_NOT_PAID", "BOOKING_CONFIRMED");
	}

	@Test
	void lateMoneyGoesBackWhenTheSeatIsGone() throws Exception {
		UUID id = held(hana, ride, 0, 4, 2);
		UUID payment = started(hana, id);
		timeIsOver(id);
		api.booked(api.passenger(), ride, 1, 2, 3);
		money(payment);
		assertThat(api.storedStatus(id)).isEqualTo("EXPIRED");
		assertThat(api.seats(ride)).containsExactly(0, 3, 0, 0);
		assertThat(refunds(id)).containsExactly("PAID_TOO_LATE " + way.payable(id));
		assertThat(inTheBooks(id)).isZero();
		api.view(hana, id)
			.andExpect(jsonPath("$.refund.amount.amountMinor").value(way.payable(id)))
			.andExpect(jsonPath("$.refund.sent").value(false));
		assertThat(messages.to(hana.id())).containsExactly("SEAT_NOT_PAID", "MONEY_BACK");
		assertThat(messages.target(hana.id(), "MONEY_BACK")).isEqualTo("BOOKING " + id);
	}

	/** Somebody who has booked again in the meantime does not get two seats for the same trip. */
	@Test
	void lateMoneyGoesBackWhenThePassengerHasBookedAgain() throws Exception {
		UUID id = held(hana, ride, 0, 4, 1);
		UUID payment = started(hana, id);
		timeIsOver(id);
		UUID again = held(hana, ride, 0, 4, 1);
		money(payment);
		assertThat(refunds(id)).containsExactly("PAID_TOO_LATE " + way.payable(id));
		assertThat(api.storedStatus(again)).isEqualTo("HELD");
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);
	}

	/** The last check and the end of the hold at the same moment: whoever is first, the seat is booked and paid once. */
	@RepeatedTest(5)
	void moneyAndTheEndOfTheHoldAtOnce() throws Exception {
		UUID id = held(hana, ride, 0, 4, 1);
		UUID payment = started(hana, id);
		provider.pay(reference(payment));
		db.execute("UPDATE booking.bookings SET hold_expires_at = now() - interval '61 seconds' WHERE id = ?", id);
		together(List.of(() -> {
			rounds.check(payment);
			return "asked";
		}, () -> {
			expiry.run(BookingStatus.HELD);
			return "expired";
		}, () -> BookingApi.outcome(start(hana, id))));
		rounds.check(payment);
		assertThat(api.storedStatus(id)).isEqualTo("CONFIRMED");
		assertThat(api.seats(ride)).containsExactly(1, 1, 1, 1);
		assertThat(inTheBooks(id)).isEqualTo(way.payable(id));
		assertThat(refunds(id)).isEmpty();
	}

	/** The passenger gives up while the money arrives: no seat, and all of it goes back once. */
	@RepeatedTest(5)
	void moneyAndACancellationAtOnce() throws Exception {
		UUID id = held(hana, ride, 0, 4, 1);
		UUID payment = started(hana, id);
		provider.pay(reference(payment));
		String token = api.token(hana, id);
		List<String> outcomes = together(List.of(() -> {
			rounds.check(payment);
			return "asked";
		}, () -> BookingApi.outcome(api.cancel(hana, id, token))));
		if (!outcomes.getLast().equals("200")) {
			// Paid first: the conditions of a booked seat are others, so the passenger has to see them.
			assertThat(outcomes.getLast()).startsWith("409");
			api.cancel(hana, id, api.token(hana, id)).andExpect(status().isOk());
		}
		rounds.check(payment);
		assertThat(api.storedStatus(id)).isEqualTo("CANCELLED");
		assertThat(api.seats(ride)).containsExactly(0, 0, 0, 0);
		assertThat(refunds(id)).hasSize(1).first().asString().endsWith(" " + way.payable(id));
		assertThat(inTheBooks(id)).isZero();
	}

	// ------------------------------------------------------------------------------------------------ giving back

	@Test
	void whoCancelsInTimeGetsEverythingBack() throws Exception {
		UUID id = bookedOnline(hana, ride, 0, 4, 1);
		api.preview(hana, id)
			.andExpect(jsonPath("$.fee.amountMinor").value(0))
			.andExpect(jsonPath("$.refund.amountMinor").value(way.payable(id)));
		api.cancel(hana, id, api.token(hana, id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paymentStatus").value("REFUNDED"))
			.andExpect(jsonPath("$.refund.amount.amountMinor").value(way.payable(id)));
		assertThat(refunds(id)).containsExactly("PASSENGER_CANCELLED " + way.payable(id));
		assertThat(inTheBooks(id)).isZero();
		assertThat(messages.to(hana.id())).doesNotContain("MONEY_BACK");
	}

	@Test
	void whoCancelsLatePaysHalfUnlessTheRideIsCancelledToo() throws Exception {
		Published soon = api.rides.publish(Instant.now().plus(Duration.ofMinutes(50)), 4);
		UUID id = bookedOnline(hana, soon, 0, 4, 1);
		long fee = way.payable(id) / 2;
		api.preview(hana, id).andExpect(jsonPath("$.fee.amountMinor").value(fee));
		api.cancel(hana, id, api.token(hana, id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.paymentStatus").value("PARTIALLY_REFUNDED"));
		assertThat(refunds(id)).containsExactly("PASSENGER_CANCELLED " + (way.payable(id) - fee));
		assertThat(inTheBooks(id)).isEqualTo(fee);

		api.rides.cancel(soon).andExpect(status().isOk());
		await(() -> refunds(id).size() == 2);
		assertThat(refunds(id)).last().isEqualTo("LATE_FEE_RETURNED " + fee);
		assertThat(paymentStatus(id)).isEqualTo("REFUNDED");
		assertThat(inTheBooks(id)).isZero();
		api.view(hana, id).andExpect(jsonPath("$.refund.amount.amountMinor").value(way.payable(id)));
		assertThat(messages.to(hana.id())).contains("MONEY_BACK");
	}

	@Test
	void aCancelledRideGivesEverythingBack() throws Exception {
		UUID booked = bookedOnline(hana, ride, 0, 4, 2);
		Passenger paying = api.passenger();
		UUID waiting = held(paying, ride, 0, 4, 1);
		UUID payment = started(paying, waiting);
		api.rides.cancel(ride).andExpect(status().isOk());
		await(() -> "CANCELLED".equals(api.storedStatus(booked)) && "CANCELLED".equals(api.storedStatus(waiting)));
		money(payment);
		assertThat(refunds(booked)).containsExactly("RIDE_CANCELLED " + way.payable(booked));
		assertThat(refunds(waiting)).containsExactly("PAID_TOO_LATE " + way.payable(waiting));
		assertThat(inTheBooks(booked) + inTheBooks(waiting)).isZero();
		assertThat(messages.to(hana.id())).contains("RIDE_CANCELLED", "MONEY_BACK");
	}

	// ------------------------------------------------------------------------------------------------ on the way

	@Test
	void whoJoinsPaysOnceTheDriverHasAccepted() throws Exception {
		Published moving = way.underWay(4);
		UUID id = UUID.fromString(JsonPath.read(body(bookOnline(hana, moving, 2, 4, 1).andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PENDING_DRIVER_APPROVAL"))), "$.id"));
		refused(start(hana, id), 409, "BOOKING_NOT_HELD");
		way.requests(moving).andExpect(jsonPath("$.items[0].paymentMethod").value("GATEWAY"));

		Instant before = Instant.now();
		way.accept(moving, id).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HELD"));
		String view = body(api.view(hana, id).andExpect(jsonPath("$.status").value("HELD")));
		assertThat(Instant.parse(JsonPath.read(view, "$.holdExpiresAt"))).isBetween(before.plusSeconds(119),
				Instant.now().plusSeconds(121));
		assertThat(messages.to(hana.id())).containsExactly("JOIN_PAY_NOW");
		way.manifest(moving).andExpect(jsonPath("$.passengers.length()").value(0));

		int told = realtime.to(moving.driverId(), UserQueue.EN_ROUTE_REQUESTS).size();
		money(started(hana, id));
		assertThat(api.storedStatus(id)).isEqualTo("CONFIRMED");
		assertThat(realtime.to(moving.driverId(), UserQueue.EN_ROUTE_REQUESTS)).hasSize(told + 1);
		way.manifest(moving).andExpect(jsonPath("$.passengers.length()").value(1));
		assertThat(messages.to(hana.id())).containsExactly("JOIN_PAY_NOW", "BOOKING_CONFIRMED");
	}

	/** The vehicle may be past the stop by now. */
	@Test
	void lateMoneyForARideOnItsWayAlwaysGoesBack() throws Exception {
		Published moving = way.underWay(4);
		UUID id = UUID.fromString(JsonPath.read(body(bookOnline(hana, moving, 2, 4, 1)), "$.id"));
		way.accept(moving, id).andExpect(status().isOk());
		UUID payment = started(hana, id);
		timeIsOver(id);
		money(payment);
		assertThat(api.storedStatus(id)).isEqualTo("EXPIRED");
		assertThat(refunds(id)).containsExactly("PAID_TOO_LATE " + way.payable(id));
		assertThat(api.seats(moving)).containsExactly(0, 0, 0, 0);
	}

	// ------------------------------------------------------------------------------------------------ the end

	/** Cash, online, a no-show who had paid and somebody who cancelled late, all on one ride. */
	@Test
	void whatWasPaidOnlineGoesToTheDriver() throws Exception {
		Published today = api.rides.publish(Instant.now().plus(Duration.ofMinutes(50)), 4);
		Passenger inCash = api.passenger();
		Passenger missing = api.passenger();
		Passenger left = api.passenger();
		UUID online = bookedOnline(hana, today, 0, 4, 1);
		UUID cash = api.booked(inCash, today, 0, 4, 1);
		UUID noShow = bookedOnline(missing, today, 0, 4, 1);
		UUID late = bookedOnline(left, today, 0, 4, 1);
		api.cancel(left, late, api.token(left, late)).andExpect(status().isOk());
		long fee = inTheBooks(late);
		assertThat(fee).isPositive();

		way.leave(today);
		db.execute("UPDATE ride.ride_stops SET arrived_at = now() - interval '4 minutes' WHERE ride_id = ? AND seq = 0",
				today.id());
		assertThat(way.results(today, board(online, "MANUAL", null), board(cash, "MANUAL", null),
				paid(cash, way.payable(cash)), event("NO_SHOW", about(noShow) + "," + location(0))))
			.containsOnly("APPLIED");

		long fares = way.payable(online) + way.payable(noShow) + fee;
		long commission = minor("commission_minor", online) + minor("commission_minor", noShow);
		long owed = minor("commission_minor", cash);
		way.complete(today)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.passengers").value(2))
			.andExpect(jsonPath("$.noShows").value(1))
			.andExpect(jsonPath("$.earnings.digitalFares.amountMinor").value(fares))
			.andExpect(jsonPath("$.earnings.cashFares.amountMinor").value(way.payable(cash)))
			.andExpect(jsonPath("$.earnings.commission.amountMinor").value(commission + owed))
			.andExpect(jsonPath("$.commissionStatus.owedForThisRide.amountMinor").value(0))
			.andExpect(jsonPath("$.commissionStatus.paidFromEarnings.amountMinor").value(owed));
		assertThat(db.resultQuery("SELECT b.balance_minor FROM ledger.account_balances b JOIN ledger.ledger_accounts a "
				+ "ON a.id = b.account_id WHERE a.code = '2310' AND a.owner_id = ?", today.driverId()).fetchOne(0, Long.class))
			.isEqualTo(fares - commission - owed);
		assertThat(db.resultQuery("SELECT sum(p.amount_minor)::bigint FROM ledger.ledger_postings p "
				+ "JOIN ledger.ledger_journals j ON j.id = p.journal_id JOIN ledger.ledger_accounts a ON a.id = p.account_id "
				+ "WHERE a.code = '2110' AND p.direction = 'DEBIT' AND j.business_ref_id = ?", today.id())
			.fetchOne(0, Long.class)).as("nothing stays behind")
			.isEqualTo(inTheBooks(online) + inTheBooks(noShow) + inTheBooks(late));
	}

}
