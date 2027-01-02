package com.condoride.api.settlement.application;

import java.time.Clock;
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
import com.condoride.api.settlement.infrastructure.EarningsStore;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import org.springframework.context.ApplicationContext;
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
	ApplicationContext context;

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

	@Test
	void onlineFaresAreTheDriversWithoutTheCommission() {
		Instant at = Instant.now();
		UUID ride = fixtures.ride(driver, at);
		// Who did not come has paid like the others; a late cancellation costs no commission.
		Settled settled = fixtures.settle(completed(ride, driver, at, carried(Paid.DIGITAL, 2, 9_000, 900),
				carried(Paid.DIGITAL_KEPT, 1, 4_500, 450), carried(Paid.DIGITAL_KEPT, 1, 2_250, 0)));
		assertThat(settled.totalOwed()).isEqualTo(Money.etb(0));
		assertThat(settled.paidFromEarnings()).isEqualTo(Money.etb(0));
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isEqualTo(15_750 - 1_350);
		assertThat(fixtures.journals(ride)).containsExactly("ONLINE_FARES");
		assertThat(earnings(ride)).isEqualTo("[2, 0, 0, 15750, 1350, 0, 14400]");
		assertThat(fixtures.position(driver)).isEqualTo("0 0 OK");
	}

	/** J3: what the driver owes is taken from what the driver gets, the oldest first. */
	@Test
	void onlineFaresPayWhatIsOwedForCash() {
		UUID before = fixtures.settled(driver, 800);
		pay(100);
		Instant at = Instant.now();
		UUID mixed = fixtures.ride(driver, at);
		Settled settled = fixtures.settle(completed(mixed, driver, at, carried(Paid.CASH, 1, 5_000, 500),
				carried(Paid.DIGITAL, 1, 1_000, 100)));
		// 900 for the driver: 700 for the earlier ride, 200 for this one.
		assertThat(settled.paidFromEarnings()).isEqualTo(Money.etb(900));
		assertThat(settled.owedForThisRide()).isEqualTo(Money.etb(300));
		assertThat(fixtures.liabilityOf(before)).isEqualTo("SETTLED 0");
		assertThat(fixtures.liabilityOf(mixed)).isEqualTo("PARTIALLY_SETTLED 300");
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isZero();
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isEqualTo(300);
		assertThat(fixtures.journals(mixed)).containsExactly("ONLINE_FARES", "CASH_COMMISSION", "PROCEEDS_APPLIED");
		assertThat(fixtures.position(driver)).isEqualTo("1 300 OK");

		UUID online = fixtures.ride(driver, at);
		Settled next = fixtures.settle(completed(online, driver, at, carried(Paid.DIGITAL, 1, 2_000, 200)));
		assertThat(next.paidFromEarnings()).isEqualTo(Money.etb(300));
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isEqualTo(1_500);
		assertThat(fixtures.position(driver)).isEqualTo("0 0 OK");
	}

	/** What the driver would owe for cash first, then what would be kept of the online fares. */
	@Test
	void aFreeJourneyCountsForCashFirst() {
		RideSettlements free = new RideSettlements(positions, payments, context.getBean(LiabilityStore.class),
				context.getBean(EarningsStore.class), ledger, (driverId, rideId, commission, at) -> Money.etb(700),
				Clock.systemUTC());
		Instant at = Instant.now();
		UUID ride = fixtures.ride(driver, at);
		Settled settled = tx.execute(status -> free.settle(completed(ride, driver, at,
				carried(Paid.CASH, 1, 5_000, 500), carried(Paid.DIGITAL, 1, 6_000, 600))));
		assertThat(settled.waived()).isEqualTo(Money.etb(700));
		assertThat(settled.totalOwed()).isEqualTo(Money.etb(0));
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isEqualTo(6_000 - 400);
		assertThat(earnings(ride)).isEqualTo("[2, 5000, 500, 6000, 600, 700, 5600]");
		// The nightly check compares the liability with this.
		assertThat(context.getBean(EarningsStore.class).settled(List.of(ride)).get(ride))
			.isEqualTo(new EarningsStore.Settled(500, 500));
	}

	private String earnings(UUID ride) {
		return db.fetchOne("SELECT riders, cash_fares_minor, commission_cash_minor, digital_fares_minor, "
				+ "commission_digital_minor, waived_minor, net_to_earnings_minor FROM settlement.ride_earnings "
				+ "WHERE ride_id = ?", ride).intoList().toString();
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

	/** As from rides that were paid online. */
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
