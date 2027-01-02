package com.condoride.api.settlement.application;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.payment.application.PaymentProvider.Outcome;
import com.condoride.api.payment.application.PaymentProvider.ProviderRefusedException;
import com.condoride.api.payment.application.PaymentProvider.ProviderUnavailableException;
import com.condoride.api.payment.application.PaymentProvider.Verification;
import com.condoride.api.payment.application.PaymentRounds;
import com.condoride.api.payment.infrastructure.TestPaymentProvider;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import org.jooq.impl.DSL;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Drivers pay online: from the app to the books, with a provider that this server plays (payments document §5, §6.4, §6.5). */
@IntegrationTest
class OnlinePaymentTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	RideSettlement settlement;

	@Autowired
	Ledger ledger;

	@Autowired
	TestPaymentProvider provider;

	@Autowired
	ApplicationContext context;

	private PaymentRounds rounds;

	private SettlementFixtures fixtures;

	private Driver driver;

	@BeforeEach
	void setUp() throws Exception {
		rounds = new PaymentRounds(context);
		PaymentRounds.online(db, true);
		fixtures = new SettlementFixtures(mvc, db, tokens, tx, settlement);
		driver = fixtures.driver();
	}

	@AfterEach
	void tearDown() {
		provider.trouble(null);
		PaymentRounds.online(db, false);
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private ResultActions send(String path, String body) throws Exception {
		return mvc.perform(post("/v1/driver" + path).header(HttpHeaders.AUTHORIZATION, driver.bearer())
			.header("Idempotency-Key", UUID.randomUUID().toString())
			.contentType(MediaType.APPLICATION_JSON)
			.content(body));
	}

	private ResultActions deposit(long santim) throws Exception {
		return send("/deposits", "{\"amountMinor\": %d}".formatted(santim));
	}

	private ResultActions settle() throws Exception {
		return send("/settlements", "{}");
	}

	private static UUID started(ResultActions answer) throws Exception {
		return UUID.fromString(JsonPath.read(RideFixtures.body(answer.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.checkoutUrl").isNotEmpty())), "$.id"));
	}

	private ResultActions read(UUID payment) throws Exception {
		return mvc.perform(get("/v1/payments/{id}", payment).header(HttpHeaders.AUTHORIZATION, driver.bearer()));
	}

	private String statusOf(UUID payment) {
		return db.resultQuery("SELECT status FROM payment.payment_intents WHERE id = ?", payment).fetchOne(0, String.class);
	}

	private String reference(UUID payment) {
		return db.resultQuery("SELECT reference FROM payment.payment_intents WHERE id = ?", payment)
			.fetchOne(0, String.class);
	}

	private void pay(UUID payment) {
		provider.pay(reference(payment));
		rounds.check(payment);
	}

	private long prepaid() {
		return ledger.balance(LedgerAccount.DRIVER_PREPAID_BALANCE, driver.id()).amountMinor();
	}

	/** {@code 1120 DEBIT 9800} of all journals about the payment. */
	private List<String> postings(UUID payment) {
		return db.resultQuery("SELECT a.code || ' ' || p.direction || ' ' || p.amount_minor FROM ledger.ledger_postings p "
				+ "JOIN ledger.ledger_journals j ON j.id = p.journal_id JOIN ledger.ledger_accounts a ON a.id = p.account_id "
				+ "WHERE j.business_ref_id = ? ORDER BY p.id", payment).fetch(0, String.class);
	}

	private ResultActions webhook(String body) throws Exception {
		return mvc.perform(post("/webhooks/arifpay").contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions chapa(String body, String signature) throws Exception {
		var request = post("/webhooks/chapa").contentType(MediaType.APPLICATION_JSON).content(body);
		return mvc.perform(signature == null ? request : request.header("x-chapa-signature", signature));
	}

	private int events(UUID payment) {
		return db.resultQuery("SELECT count(*)::int FROM payment.provider_events WHERE reference = ?", reference(payment))
			.fetchOne(0, Integer.class);
	}

	private static String event(String reference) {
		return "{\"nonce\": \"%s\", \"transactionStatus\": \"SUCCESS\", \"phone\": \"251900000000\"}".formatted(reference);
	}

	private static String chapaEvent(String reference) {
		return "{\"event\": \"charge.success\", \"tx_ref\": \"%s\", \"status\": \"success\", \"first_name\": \"Abel\"}"
			.formatted(reference);
	}

	private static String signed(String body) {
		return TestPaymentProvider.sign(body.getBytes(StandardCharsets.UTF_8));
	}

	// ------------------------------------------------------------------------------------------------ the usual way

	@Test
	void commissionIsPaidWhenTheProviderSaysSoAndNotBefore() throws Exception {
		UUID first = fixtures.settled(driver.id(), 4_000);
		UUID second = fixtures.settled(driver.id(), 6_000);
		UUID payment = started(settle().andExpect(jsonPath("$.amount.amountMinor").value(10_000))
			.andExpect(jsonPath("$.purpose").value("DRIVER_SETTLEMENT")));

		rounds.check(payment);
		read(payment).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"));
		assertThat(fixtures.position(driver.id())).isEqualTo("2 10000 OK");

		pay(payment);
		read(payment).andExpect(jsonPath("$.status").value("SUCCEEDED")).andExpect(jsonPath("$.checkoutUrl").doesNotExist());
		assertThat(fixtures.liabilityOf(first)).isEqualTo("SETTLED 0");
		assertThat(fixtures.liabilityOf(second)).isEqualTo("SETTLED 0");
		assertThat(fixtures.position(driver.id())).isEqualTo("0 0 OK");
		// The provider keeps 2%, which Condo Ride bears.
		assertThat(postings(payment)).containsExactly("1120 DEBIT 9800", "5110 DEBIT 200", "1310 CREDIT 10000");
		mvc.perform(get("/v1/driver/wallet/transactions").header(HttpHeaders.AUTHORIZATION, driver.bearer()))
			.andExpect(jsonPath("$.items[0].type").value("PAYMENT"))
			.andExpect(jsonPath("$.items[0].amount.amountMinor").value(10_000));
	}

	@Test
	void aDepositPaysWhatIsOwedAndTheRestIsPrepaid() throws Exception {
		UUID ride = fixtures.settled(driver.id(), 4_000);
		UUID payment = started(deposit(10_000));
		pay(payment);
		assertThat(fixtures.liabilityOf(ride)).isEqualTo("SETTLED 0");
		assertThat(prepaid()).isEqualTo(6_000);
		assertThat(postings(payment)).containsExactly("1120 DEBIT 9800", "5110 DEBIT 200", "2320 CREDIT 10000",
				"2320 DEBIT 4000", "1310 CREDIT 4000");
	}

	@Test
	void onlyTheChosenRidesArePaid() throws Exception {
		UUID older = fixtures.settled(driver.id(), 4_000);
		UUID chosen = fixtures.settled(driver.id(), 6_000);
		UUID payment = started(send("/settlements",
				"{\"liabilityIds\": [\"%s\"]}".formatted(fixtures.liability(chosen)))
			.andExpect(jsonPath("$.amount.amountMinor").value(6_000)));
		pay(payment);
		assertThat(fixtures.liabilityOf(older)).isEqualTo("OPEN 4000");
		assertThat(fixtures.liabilityOf(chosen)).isEqualTo("SETTLED 0");
	}

	/** Finance recorded a transfer for the same commission in the meantime. */
	@Test
	void whatWasPaidOtherwiseInTheMeantimeBecomesPrepaid() throws Exception {
		fixtures.settled(driver.id(), 4_000);
		UUID payment = started(settle());
		DriverAccounts accounts = context.getBean(DriverAccounts.class);
		tx.executeWithoutResult(
				status -> accounts.settleManually(SettlementFixtures.decision(), driver.id(), Money.etb(4_000)));
		pay(payment);
		assertThat(statusOf(payment)).isEqualTo("SUCCEEDED");
		assertThat(prepaid()).isEqualTo(4_000);
		assertThat(fixtures.position(driver.id())).isEqualTo("0 0 OK");
	}

	// ------------------------------------------------------------------------------------------------ webhooks

	@Test
	void aWebhookMakesTheServerAskAtOnceAndARepeatChangesNothing() throws Exception {
		UUID payment = started(deposit(10_000));
		provider.pay(reference(payment));
		rounds.run();
		assertThat(statusOf(payment)).as("the first check comes after 30 seconds").isEqualTo("PENDING");

		String body = event(reference(payment));
		webhook(body).andExpect(status().isOk());
		rounds.run();
		assertThat(statusOf(payment)).isEqualTo("SUCCEEDED");
		assertThat(db.resultQuery("SELECT verification_source FROM payment.payment_intents WHERE id = ?", payment)
			.fetchOne(0, String.class)).isEqualTo("WEBHOOK");

		webhook(body).andExpect(status().isOk());
		rounds.run();
		assertThat(prepaid()).isEqualTo(10_000);
		assertThat(events(payment)).isEqualTo(1);
	}

	/** A webhook that says "success" gives nothing while the provider itself does not confirm it. */
	@Test
	void aWebhookAloneIsNeverBelieved() throws Exception {
		UUID payment = started(deposit(10_000));
		String body = event(reference(payment));
		webhook(body).andExpect(status().isOk());
		rounds.run();
		assertThat(statusOf(payment)).isEqualTo("PENDING");
		assertThat(prepaid()).isZero();
	}

	@Test
	void whatIsNotSignedByTheProviderIsRefused() throws Exception {
		UUID payment = started(deposit(10_000));
		String signed = chapaEvent(reference(payment));
		chapa(signed, null).andExpect(status().isUnauthorized());
		chapa(signed, signed(signed + " ")).andExpect(status().isUnauthorized());
		chapa("x".repeat(70_000), null).andExpect(status().isContentTooLarge());
		webhook("{\"transactionStatus\": \"SUCCESS\"}").andExpect(status().isUnauthorized());
		mvc.perform(post("/webhooks/somebody").content(signed)).andExpect(status().isNotFound());
		assertThat(events(payment)).isZero();
	}

	@Test
	void aPaymentThatWeDoNotKnowIsKeptForSomebodyToLookInto() throws Exception {
		String reference = "ELSEWHERE-" + UUID.randomUUID();
		for (String body : List.of(chapaEvent(reference), chapaEvent(reference) + "\n")) {
			chapa(body, signed(body)).andExpect(status().isOk());
		}
		assertThat(db.resultQuery("SELECT exception_type || ' ' || status FROM payment.reconciliation_exceptions "
				+ "WHERE reference = ?", reference).fetch(0, String.class)).containsExactly("UNKNOWN_REFERENCE OPEN");
		// Not from a provider that does not sign: anybody could fill the list.
		String invented = "ELSEWHERE-" + UUID.randomUUID();
		webhook(event(invented)).andExpect(status().isOk());
		assertThat(db.fetchCount(DSL.table("payment.reconciliation_exceptions"), DSL.field("reference").eq(invented)))
			.isZero();
	}

	// ------------------------------------------------------------------------------------------------ not the usual way

	@Test
	void anotherAmountGivesNothingUntilSomebodyHasLooked() throws Exception {
		UUID payment = started(deposit(10_000));
		provider.answer(reference(payment), new Verification(Outcome.SUCCEEDED, Money.etb(1_000), Money.etb(20)));
		rounds.check(payment);
		assertThat(statusOf(payment)).isEqualTo("UNDER_REVIEW");
		assertThat(prepaid()).isZero();
		assertThat(postings(payment)).isEmpty();
		assertThat(db.resultQuery("SELECT exception_type FROM payment.reconciliation_exceptions WHERE payment_intent_id = ?",
				payment).fetch(0, String.class)).containsExactly("AMOUNT_MISMATCH");
		// Other money than birr, too.
		UUID dollars = started(deposit(10_000));
		provider.answer(reference(dollars), new Verification(Outcome.SUCCEEDED, new Money(10_000, "USD"), null));
		rounds.check(dollars);
		assertThat(statusOf(dollars)).isEqualTo("UNDER_REVIEW");
	}

	@Test
	void moneyThatComesAfterTheTimeStillCounts() throws Exception {
		UUID payment = started(deposit(10_000));
		db.execute("UPDATE payment.payment_intents SET expires_at = now() - interval '1 minute' WHERE id = ?", payment);
		rounds.check(payment);
		read(payment).andExpect(jsonPath("$.status").value("EXPIRED")).andExpect(jsonPath("$.checkoutUrl").doesNotExist());
		pay(payment);
		assertThat(statusOf(payment)).isEqualTo("SUCCEEDED");
		assertThat(prepaid()).isEqualTo(10_000);
	}

	@Test
	void aFailedPaymentCanBeTriedAgainAndBothCountIfBothArePaid() throws Exception {
		UUID first = started(deposit(10_000));
		provider.answer(reference(first), Verification.of(Outcome.FAILED));
		rounds.check(first);
		assertThat(statusOf(first)).isEqualTo("FAILED");
		UUID second = started(deposit(10_000));
		assertThat(second).isNotEqualTo(first);
		pay(second);
		pay(first);
		assertThat(prepaid()).isEqualTo(20_000);
	}

	@Test
	void askingAgainLeadsToTheSamePaymentAndAskingForSomethingElseToAnother() throws Exception {
		UUID payment = started(deposit(10_000));
		assertThat(started(deposit(10_000))).isEqualTo(payment);
		UUID other = started(deposit(20_000));
		assertThat(other).isNotEqualTo(payment);
		assertThat(statusOf(payment)).isEqualTo("CANCELLED");
		assertThat(statusOf(other)).isEqualTo("PENDING");
	}

	@Test
	void withoutTheProviderNothingIsStartedAndNothingIsLost() throws Exception {
		provider.trouble(new ProviderUnavailableException("down"));
		deposit(10_000).andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.code").value("PROVIDER_UNAVAILABLE"));
		provider.trouble(new ProviderRefusedException("no"));
		deposit(10_000).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("METHOD_UNAVAILABLE"));
		assertThat(db.resultQuery("SELECT status || ' ' || (next_check_at IS NOT NULL) FROM payment.payment_intents "
				+ "WHERE payer_user_id = ? ORDER BY created_at", driver.id()).fetch(0, String.class))
			.as("without an answer it is asked about, after a refusal it is not")
			.containsExactly("FAILED true", "FAILED false");
		provider.trouble(null);
		UUID payment = started(deposit(10_000));
		provider.pay(reference(payment));
		provider.trouble(new ProviderUnavailableException("down"));
		rounds.check(payment);
		assertThat(statusOf(payment)).isEqualTo("PENDING");
		provider.trouble(null);
		rounds.check(payment);
		assertThat(prepaid()).isEqualTo(10_000);
	}

	/** The server stopped between storing the payment and the answer of the provider. */
	@Test
	void aPaymentThatNeverStartedDoesNotBlockTheNextOne() throws Exception {
		UUID payment = started(deposit(10_000));
		db.execute("UPDATE payment.payment_intents SET status = 'CREATED', checkout_url = NULL WHERE id = ?", payment);
		deposit(10_000).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("REQUEST_IN_PROGRESS"));
		rounds.check(payment);
		assertThat(statusOf(payment)).isEqualTo("FAILED");
		started(deposit(10_000));
	}

	// ------------------------------------------------------------------------------------------------ rules

	/** Switched off while somebody is paying: nobody starts any more, and the money that comes still counts. */
	@Test
	void withoutTheSwitchNobodyStartsToPay() throws Exception {
		UUID payment = started(deposit(10_000));
		PaymentRounds.online(db, false);
		deposit(10_000).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("METHOD_UNAVAILABLE"));
		pay(payment);
		assertThat(prepaid()).isEqualTo(10_000);
	}

	@Test
	void limits() throws Exception {
		settle().andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
		deposit(4_999).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		deposit(500_001).andExpect(status().isUnprocessableContent())
			.andExpect(jsonPath("$.code").value("PREPAID_LIMIT_EXCEEDED"));
		deposit(Long.MAX_VALUE).andExpect(status().isUnprocessableContent());
		UUID mine = fixtures.settled(driver.id(), 4_000);
		// What is owed comes off first, so a little more is possible.
		started(deposit(504_000));
		UUID others = fixtures.settled(fixtures.driver().id(), 4_000);
		send("/settlements", "{\"liabilityIds\": [\"%s\", \"%s\"]}"
			.formatted(fixtures.liability(mine), fixtures.liability(others))).andExpect(status().isConflict());
	}

	@Test
	void nobodySeesThePaymentOfSomebodyElse() throws Exception {
		UUID payment = started(deposit(10_000));
		mvc.perform(get("/v1/payments/{id}", payment).header(HttpHeaders.AUTHORIZATION, fixtures.driver().bearer()))
			.andExpect(status().isNotFound());
	}

	/** Checks, webhooks and new rides of one driver at the same moment: booked once, and nobody waits for the other forever. */
	@Test
	void theSameMoneyIsBookedOnceHoweverManyAsk() throws Exception {
		fixtures.settled(driver.id(), 4_000);
		UUID payment = started(settle());
		provider.pay(reference(payment));
		String body = event(reference(payment));
		CountDownLatch go = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
			List<Future<?>> all = new ArrayList<>();
			for (int i = 0; i < 4; i++) {
				all.add(pool.submit(() -> {
					go.await();
					webhook(body).andExpect(status().isOk());
					rounds.check(payment);
					return null;
				}));
				all.add(pool.submit(() -> {
					go.await();
					// Either the payment that runs, or nothing to pay any more.
					assertThat(settle().andReturn().getResponse().getStatus()).isIn(201, 409);
					return null;
				}));
			}
			go.countDown();
			for (Future<?> one : all) {
				one.get();
			}
		}
		rounds.check(payment);
		assertThat(statusOf(payment)).isEqualTo("SUCCEEDED");
		assertThat(postings(payment)).containsExactly("1120 DEBIT 3920", "5110 DEBIT 80", "1310 CREDIT 4000");
		assertThat(prepaid()).isZero();
		assertThat(fixtures.position(driver.id())).isEqualTo("0 0 OK");
	}

}
