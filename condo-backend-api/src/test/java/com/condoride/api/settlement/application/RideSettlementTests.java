package com.condoride.api.settlement.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.CashEligibility;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.booking.application.RideSettlement.Paid;
import com.condoride.api.booking.application.RideSettlement.Settled;
import com.condoride.api.ledger.application.Journal;
import com.condoride.api.ledger.application.Journal.Actor;
import com.condoride.api.ledger.application.Journal.Lines;
import com.condoride.api.ledger.application.Journal.Ref;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.settlement.application.CashPositions.Cause;
import com.condoride.api.settlement.application.CashPositions.Reason;
import com.condoride.api.settlement.application.CommissionPayments.Source;
import com.condoride.api.settlement.application.CommissionPayments.SourceType;
import com.condoride.api.settlement.application.DriverAccounts.Limits;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.settlement.application.SettlementFixtures.carried;
import static com.condoride.api.settlement.application.SettlementFixtures.completed;
import static com.condoride.api.settlement.application.SettlementFixtures.decision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

/** What a completed ride costs, and paying it oldest first from every source (AC-12, AC-13, AC-14). */
@IntegrationTest
class RideSettlementTests {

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
	CommissionPayments payments;

	@Autowired
	CashPositions positions;

	@Autowired
	CashEligibility eligibility;

	@Autowired
	DriverAccounts accounts;

	@Autowired
	Ledger ledger;

	@Autowired
	SettlementEventProbe events;

	private SettlementFixtures fixtures;

	private UUID driver;

	@BeforeEach
	void setUp() throws Exception {
		fixtures = new SettlementFixtures(mvc, db, tokens, tx, settlement);
		driver = fixtures.driver().id();
	}

	private long balance(LedgerAccount account) {
		return ledger.balance(account, driver).amountMinor();
	}

	private boolean mayTakeCash() {
		return Boolean.TRUE.equals(tx.execute(status -> eligibility.mayTakeCash(driver)));
	}

	private void pay(long santim) {
		tx.executeWithoutResult(status -> accounts.settleManually(decision(), driver, Money.etb(santim)));
	}

	// ------------------------------------------------------------------------------------------------ settling

	@Test
	void onlyCollectedCashCostsCommissionAndTheBookingsSayHowMuch() {
		Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
		UUID ride = fixtures.ride(driver, at);
		// Not 10 %: the snapshot counts, nothing is calculated again.
		Settled settled = fixtures.settle(completed(ride, driver, at, carried(Paid.CASH, 2, 9_000, 777),
				carried(Paid.CASH, 1, 4_500, 333), carried(Paid.NOT_PAID, 1, 4_500, 450)));
		assertThat(settled.owedForThisRide()).isEqualTo(Money.etb(1_110));
		assertThat(settled.paidFromPrepaid()).isEqualTo(Money.etb(0));
		assertThat(settled.totalOwed()).isEqualTo(Money.etb(1_110));
		assertThat(settled.standing().unsettledRides()).isEqualTo(1);
		assertThat(settled.standing().eligible()).isTrue();
		assertThat(fixtures.liabilityOf(ride)).isEqualTo("OPEN 1110");
		assertThat(fixtures.journals(ride)).containsExactly("CASH_COMMISSION");
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isEqualTo(1_110);
		assertThat(db.fetchOne("SELECT riders, seats_offered, cash_fares_minor, commission_cash_minor, "
				+ "digital_fares_minor, net_to_earnings_minor, cardinality(journal_ids) FROM settlement.ride_earnings "
				+ "WHERE ride_id = ?", ride).intoList()).hasToString("[4, 4, 13500, 1110, 0, 0, 1]");
	}

	@Test
	void aRideWithoutCashHasEarningsButNoLiability() {
		Instant at = Instant.now();
		UUID unpaid = fixtures.ride(driver, at);
		UUID empty = fixtures.ride(driver, at);
		fixtures.settle(completed(unpaid, driver, at, carried(Paid.NOT_PAID, 1, 4_500, 450)));
		Settled settled = fixtures.settle(completed(empty, driver, at));
		assertThat(settled.totalOwed()).isEqualTo(Money.etb(0));
		assertThat(settled.standing().unsettledRides()).isZero();
		assertThat(db.fetchValue("SELECT count(*) FROM settlement.ride_earnings WHERE driver_id = ?", driver))
			.isEqualTo(2L);
		assertThat(db.fetchValue("SELECT count(*) FROM settlement.commission_liabilities WHERE driver_id = ?", driver))
			.isEqualTo(0L);
	}

	@Test
	void aRideIsSettledOnce() {
		UUID ride = fixtures.settled(driver, 500);
		assertThatIllegalStateException().isThrownBy(() -> fixtures
			.settle(completed(ride, driver, Instant.now(), carried(Paid.CASH, 1, 7_000, 700))));
		// Also by the table itself.
		assertThatExceptionOfType(DuplicateKeyException.class)
			.isThrownBy(() -> fixtures.settle(completed(ride, driver, Instant.now())));
		assertThat(fixtures.position(driver)).isEqualTo("1 500 OK");
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isEqualTo(500);
	}

	/** Nothing can take digital money before M6; dropping it silently would cost the driver the fare. */
	@Test
	void digitalMoneyIsRefusedForNow() {
		Instant at = Instant.now();
		UUID ride = fixtures.ride(driver, at);
		assertThatIllegalStateException()
			.isThrownBy(() -> fixtures.settle(completed(ride, driver, at, carried(Paid.DIGITAL, 1, 4_500, 450))));
	}

	@Test
	void thePrepaidBalancePaysAtOnceAsFarAsItGoes() {
		pay(800);
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isEqualTo(800);
		UUID first = fixtures.settled(driver, 500);
		assertThat(fixtures.liabilityOf(first)).isEqualTo("SETTLED 0");
		assertThat(fixtures.journals(first)).containsExactly("CASH_COMMISSION", "PREPAID_APPLIED");

		Instant at = Instant.now();
		UUID second = fixtures.ride(driver, at);
		Settled settled = fixtures.settle(completed(second, driver, at, carried(Paid.CASH, 1, 5_000, 500)));
		assertThat(settled.paidFromPrepaid()).isEqualTo(Money.etb(300));
		assertThat(settled.owedForThisRide()).isEqualTo(Money.etb(200));
		assertThat(fixtures.liabilityOf(second)).isEqualTo("PARTIALLY_SETTLED 200");
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isZero();
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isEqualTo(200);
		assertThat(fixtures.position(driver)).isEqualTo("1 200 OK");
	}

	// ------------------------------------------------------------------------------------------------ paying (AC-13)

	@Test
	void everySourcePaysTheOldestFirst() {
		UUID oldest = fixtures.settled(driver, 300);
		UUID middle = fixtures.settled(driver, 300);
		UUID newest = fixtures.settled(driver, 300);

		// ADJUSTMENT: a transfer that finance recorded.
		pay(100);
		assertThat(fixtures.liabilityOf(oldest)).isEqualTo("PARTIALLY_SETTLED 200");
		assertThat(fixtures.liabilityOf(middle)).isEqualTo("OPEN 300");

		// DIRECT_PAYMENT: a verified online payment closes the first and part of the second.
		assertThat(from(SourceType.DIRECT_PAYMENT, LedgerAccount.CLEARING_CHAPA, JournalType.DIRECT_SETTLEMENT, 350, true))
			.extracting(CommissionPayments.Paid::commission, CommissionPayments.Paid::rest)
			.containsExactly(Money.etb(350), Money.etb(0));
		assertThat(fixtures.liabilityOf(oldest)).isEqualTo("SETTLED 0");
		assertThat(fixtures.liabilityOf(middle)).isEqualTo("PARTIALLY_SETTLED 150");

		// DIGITAL_PROCEEDS: from the earnings account, which has to have the money.
		assertThatIllegalStateException().isThrownBy(() -> from(SourceType.DIGITAL_PROCEEDS,
				LedgerAccount.DRIVER_EARNINGS_PAYABLE, JournalType.PROCEEDS_APPLIED, 200, false));
		assertThat(fixtures.liabilityOf(middle)).isEqualTo("PARTIALLY_SETTLED 150");
		earned(200);
		from(SourceType.DIGITAL_PROCEEDS, LedgerAccount.DRIVER_EARNINGS_PAYABLE, JournalType.PROCEEDS_APPLIED, 200, false);
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isZero();
		assertThat(fixtures.liabilityOf(newest)).isEqualTo("PARTIALLY_SETTLED 250");

		// More than is owed: the rest is prepaid, and the next ride is paid from it (PREPAID_BALANCE).
		pay(1_000);
		assertThat(fixtures.liabilityOf(newest)).isEqualTo("SETTLED 0");
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isEqualTo(750);
		assertThat(fixtures.position(driver)).isEqualTo("0 0 OK");
		UUID next = fixtures.settled(driver, 700);
		assertThat(fixtures.liabilityOf(next)).isEqualTo("SETTLED 0");
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isEqualTo(50);
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isZero();

		assertThat(db.resultQuery("SELECT a.source_type || ' ' || a.amount_minor FROM settlement.settlement_allocations a "
				+ "JOIN settlement.commission_liabilities l ON l.id = a.liability_id WHERE l.driver_id = ? "
				+ "ORDER BY a.created_at, l.created_at", driver).fetch(0, String.class))
			.containsExactly("ADJUSTMENT 100", "DIRECT_PAYMENT 200", "DIRECT_PAYMENT 150", "DIGITAL_PROCEEDS 150",
					"DIGITAL_PROCEEDS 50", "ADJUSTMENT 250", "PREPAID_BALANCE 700");
	}

	@Test
	void aBalancePaysNothingWhenNothingIsOwed() {
		earned(200);
		CommissionPayments.Paid paid = from(SourceType.DIGITAL_PROCEEDS, LedgerAccount.DRIVER_EARNINGS_PAYABLE,
				JournalType.PROCEEDS_APPLIED, 200, false);
		assertThat(paid.journal()).isNull();
		assertThat(paid.rest()).isEqualTo(Money.etb(200));
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isEqualTo(200);
	}

	private CommissionPayments.Paid from(SourceType type, LedgerAccount account, JournalType journal, long santim,
			boolean received) {
		UUID ref = UUID.randomUUID();
		return tx.execute(status -> {
			var position = positions.lock(driver);
			Source source = new Source(type, ref, account, journal, "TEST:" + ref, new Ref("DRIVER", driver),
					Actor.SYSTEM, null);
			CommissionPayments.Paid paid = received ? payments.receive(position, source, Money.etb(santim))
					: payments.payFromBalance(position, source, Money.etb(santim));
			positions.save(position, Cause.system(Reason.PAYMENT_RECEIVED), false);
			return paid;
		});
	}

	/** What a digitally paid ride will bring (M6). */
	private void earned(long santim) {
		String key = "TEST:" + UUID.randomUUID();
		tx.executeWithoutResult(status -> ledger.post(new Journal("TEST", key,
				new Ref("DRIVER", driver), null, Instant.now(), Actor.SYSTEM, null,
				new Lines(driver)
					.debit(LedgerAccount.BOOKING_FUNDS_HELD, Money.etb(santim))
					.credit(LedgerAccount.DRIVER_EARNINGS_PAYABLE, Money.etb(santim))
					.list())));
	}

	// ------------------------------------------------------------------------------------------------ limits (AC-14)

	@Test
	void theTenthUnpaidRideEndsCashAndPayingOneBringsItBack() throws Exception {
		for (int i = 0; i < 7; i++) {
			fixtures.settled(driver, 100);
		}
		assertThat(positions.standing(driver).warning()).isFalse();
		fixtures.settled(driver, 100);
		assertThat(positions.standing(driver).warning()).isTrue();
		fixtures.settled(driver, 100);
		assertThat(mayTakeCash()).isTrue();
		assertThat(fixtures.history(driver)).isEmpty();

		fixtures.settled(driver, 100);
		assertThat(mayTakeCash()).isFalse();
		assertThat(eligibility.restricted(List.of(driver, UUID.randomUUID()))).containsExactly(driver);
		assertThat(fixtures.position(driver)).isEqualTo("10 1000 MAX_RIDES");

		pay(99);
		assertThat(mayTakeCash()).isFalse();
		pay(1);
		assertThat(mayTakeCash()).isTrue();
		assertThat(fixtures.history(driver)).containsExactly("RIDE_COMPLETED false DRIVER", "PAYMENT_RECEIVED true STAFF");

		long deadline = System.nanoTime() + 10_000_000_000L;
		while (events.of(driver).size() < 2 && System.nanoTime() < deadline) {
			Thread.sleep(50);
		}
		assertThat(events.of(driver)).extracting(event -> event.eligible() + " " + event.restriction() + " " + event.cause())
			.containsExactlyInAnyOrder("false MAX_RIDES RIDE_COMPLETED", "true null PAYMENT_RECEIVED");
	}

	@Test
	void owingTheHighestAmountEndsCash() {
		fixtures.settled(driver, 99_999);
		assertThat(mayTakeCash()).isTrue();
		fixtures.settled(driver, 1);
		assertThat(mayTakeCash()).isFalse();
		assertThat(fixtures.position(driver)).isEqualTo("2 100000 MAX_AMOUNT");
		pay(1);
		assertThat(mayTakeCash()).isTrue();
	}

	@Test
	void bothLimitsAtOnce() {
		tx.executeWithoutResult(status -> accounts.setLimits(decision(), driver, new Limits(1, Money.etb(50))));
		fixtures.settled(driver, 50);
		assertThat(fixtures.position(driver)).isEqualTo("1 50 BOTH");
	}

}
