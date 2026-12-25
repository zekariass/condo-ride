package com.condoride.api.settlement.application;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.CashEligibility;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.settlement.application.DriverAccounts.Decision;
import com.condoride.api.settlement.application.DriverAccounts.Limits;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.settlement.application.SettlementFixtures.decision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What finance can do to a driver's account, once per approval. */
@IntegrationTest
class DriverAccountsTests {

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
	DriverAccounts accounts;

	@Autowired
	CashPositions positions;

	@Autowired
	CashEligibility eligibility;

	@Autowired
	Ledger ledger;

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

	private boolean mayTakeCash(UUID driverId) {
		return Boolean.TRUE.equals(tx.execute(status -> eligibility.mayTakeCash(driverId)));
	}

	private void act(Runnable change) {
		tx.executeWithoutResult(status -> change.run());
	}

	private void refused(ErrorCode code, Runnable change) {
		assertThatExceptionOfType(ApiException.class).isThrownBy(() -> act(change))
			.satisfies(ex -> assertThat(ex.code()).isEqualTo(code));
	}

	@Test
	void anApprovalIsCarriedOutOnceAlsoFromManyThreads() throws Exception {
		UUID ride = fixtures.settled(driver, 1_000);
		Decision decision = decision();
		List<Callable<Boolean>> same = Stream.generate(() -> (Callable<Boolean>) () -> {
			act(() -> accounts.settleManually(decision, driver, Money.etb(400)));
			return true;
		}).limit(8).toList();
		RideFixtures.together(same);
		assertThat(fixtures.liabilityOf(ride)).isEqualTo("PARTIALLY_SETTLED 600");
		assertThatIllegalStateException()
			.isThrownBy(() -> act(() -> accounts.writeOff(decision, fixtures.liability(ride))));

		Decision writeOff = decision();
		act(() -> accounts.writeOff(writeOff, fixtures.liability(ride)));
		act(() -> accounts.writeOff(writeOff, fixtures.liability(ride)));
		assertThat(fixtures.liabilityOf(ride)).isEqualTo("WRITTEN_OFF 0");
		assertThat(fixtures.position(driver)).isEqualTo("0 0 OK");
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isZero();
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isZero();
		refused(ErrorCode.INVALID_STATE, () -> accounts.writeOff(decision(), fixtures.liability(ride)));
		refused(ErrorCode.INVALID_STATE, () -> accounts.reverse(decision(), fixtures.liability(ride)));
	}

	@Test
	void anUnpaidRideIsReversedCompletely() {
		UUID ride = fixtures.settled(driver, 1_000);
		Decision decision = decision();
		act(() -> accounts.reverse(decision, fixtures.liability(ride)));
		act(() -> accounts.reverse(decision, fixtures.liability(ride)));
		assertThat(fixtures.liabilityOf(ride)).isEqualTo("REVERSED 0");
		assertThat(fixtures.position(driver)).isEqualTo("0 0 OK");
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isZero();
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isZero();
		assertThat(db.fetchValue("SELECT reverses_journal_id IS NOT NULL FROM ledger.ledger_journals WHERE approval_id = ?",
				decision.approvalId())).isEqualTo(true);
		refused(ErrorCode.INVALID_STATE, () -> accounts.reverse(decision(), fixtures.liability(ride)));
	}

	/** What had been paid is the driver's again: first for other rides, the rest prepaid. */
	@Test
	void whatWasPaidForAReversedRidePaysOtherRides() {
		UUID first = fixtures.settled(driver, 1_000);
		UUID second = fixtures.settled(driver, 300);
		act(() -> accounts.settleManually(decision(), driver, Money.etb(1_000)));
		assertThat(fixtures.liabilityOf(first)).isEqualTo("SETTLED 0");
		act(() -> accounts.reverse(decision(), fixtures.liability(first)));
		assertThat(fixtures.liabilityOf(first)).isEqualTo("REVERSED 0");
		assertThat(fixtures.liabilityOf(second)).isEqualTo("SETTLED 0");
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isEqualTo(700);
		assertThat(fixtures.position(driver)).isEqualTo("0 0 OK");
	}

	@Test
	void aPartlyPaidRideGivesBackThatPart() {
		UUID ride = fixtures.settled(driver, 1_000);
		act(() -> accounts.settleManually(decision(), driver, Money.etb(400)));
		act(() -> accounts.reverse(decision(), fixtures.liability(ride)));
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isZero();
		assertThat(balance(LedgerAccount.DRIVER_PREPAID_BALANCE)).isEqualTo(400);
	}

	@Test
	void anOverrideAllowsCashUntilItEnds() {
		act(() -> accounts.setLimits(decision(), driver, new Limits(1, Money.etb(100_000))));
		fixtures.settled(driver, 500);
		assertThat(mayTakeCash(driver)).isFalse();
		act(() -> accounts.override(decision(), driver, Instant.now().plus(Duration.ofDays(2))));
		assertThat(mayTakeCash(driver)).isTrue();
		assertThat(positions.standing(driver).overrideUntil()).isNotNull();
		act(() -> accounts.override(decision(), driver, null));
		assertThat(mayTakeCash(driver)).isFalse();

		// It just ends, without waiting for the job; the job records it.
		act(() -> accounts.override(decision(), driver, Instant.now().plus(Duration.ofDays(2))));
		db.execute("UPDATE settlement.driver_cash_positions SET override_until = now() - interval '1 second' "
				+ "WHERE driver_id = ?", driver);
		assertThat(mayTakeCash(driver)).isFalse();
		assertThat(positions.standing(driver).overrideUntil()).isNull();
		assertThat(fixtures.position(driver)).isEqualTo("1 500 OK");
		positions.upkeep();
		positions.upkeep();
		assertThat(fixtures.position(driver)).isEqualTo("1 500 MAX_RIDES");
		assertThat(fixtures.history(driver)).containsExactly("LIMITS_CHANGED true STAFF", "RIDE_COMPLETED false DRIVER",
				"OVERRIDE_SET true STAFF", "OVERRIDE_REMOVED false STAFF", "OVERRIDE_SET true STAFF",
				"OVERRIDE_ENDED false SYSTEM");
	}

	@Test
	void anOverrideEndsWithinThirtyDays() {
		refused(ErrorCode.INVALID_STATE, () -> accounts.override(decision(), driver, Instant.now().minusSeconds(1)));
		refused(ErrorCode.INVALID_STATE,
				() -> accounts.override(decision(), driver, Instant.now().plus(Duration.ofDays(31))));
	}

	@Test
	void generalLimitsReachEverybodyWithoutLimitsOfTheirOwn() {
		UUID own = fixtures.driver().id();
		fixtures.settled(driver, 500);
		act(() -> accounts.setLimits(decision(), own, new Limits(5, Money.etb(70_000))));
		fixtures.settled(own, 500);
		try {
			act(() -> accounts.setLimits(decision(), null, new Limits(1, Money.etb(60_000))));
			assertThat(mayTakeCash(driver)).isFalse();
			assertThat(mayTakeCash(own)).isTrue();
			// Somebody without a position yet.
			assertThat(positions.standing(fixtures.driver().id()).maxRides()).isEqualTo(1);
			act(() -> accounts.setLimits(decision(), own, null));
			assertThat(mayTakeCash(own)).isFalse();
		}
		finally {
			act(() -> accounts.setLimits(decision(), null, new Limits(10, Money.etb(100_000))));
		}
		assertThat(mayTakeCash(driver)).isTrue();
		assertThat(mayTakeCash(own)).isTrue();
		assertThat(fixtures.history(driver)).containsExactly("LIMITS_CHANGED false STAFF", "LIMITS_CHANGED true STAFF");
	}

	@Test
	void unknownDriversAndLiabilitiesAreNotFound() {
		UUID nobody = UUID.randomUUID();
		refused(ErrorCode.NOT_FOUND, () -> accounts.settleManually(decision(), nobody, Money.etb(1)));
		refused(ErrorCode.NOT_FOUND, () -> accounts.override(decision(), nobody, null));
		refused(ErrorCode.NOT_FOUND, () -> accounts.setLimits(decision(), nobody, null));
		refused(ErrorCode.NOT_FOUND, () -> accounts.reverse(decision(), nobody));
		refused(ErrorCode.NOT_FOUND, () -> accounts.writeOff(decision(), nobody));
	}

	@Test
	void allocationsLimitsAndHistoryAreNeverChanged() {
		fixtures.settled(driver, 500);
		act(() -> accounts.settleManually(decision(), driver, Money.etb(100)));
		act(() -> accounts.setLimits(decision(), driver, new Limits(1, Money.etb(100_000))));
		for (String statement : List.of("UPDATE settlement.settlement_allocations SET amount_minor = amount_minor",
				"DELETE FROM settlement.settlement_allocations", "TRUNCATE settlement.settlement_allocations",
				"UPDATE settlement.cash_limits SET max_rides = max_rides", "DELETE FROM settlement.cash_limits",
				"UPDATE settlement.driver_cash_eligibility_history SET note = note",
				"DELETE FROM settlement.driver_cash_eligibility_history")) {
			assertThatThrownBy(() -> db.execute(statement)).as(statement).hasStackTraceContaining("append-only");
		}
	}

}
