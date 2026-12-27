package com.condoride.api.settlement.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.CashEligibility;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.settlement.application.DriverAccounts.Limits;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.settlement.application.SettlementFixtures.decision;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Everything at once, on few drivers so that it collides: rides, payments, reversals, write-offs, overrides, limits and
 * cash bookings from many threads, with the checks running meanwhile. Nothing may deadlock, and the books must be right
 * at every moment and at the end.
 */
@IntegrationTest
class SettlementSoakTests {

	private static final Duration TIME = Duration.ofSeconds(45);

	private static final int LEAST = 600;

	private static final int THREADS = 12;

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
	CashEligibility eligibility;

	@Autowired
	DriverAccounts accounts;

	@Autowired
	CashPositions positions;

	@Autowired
	FinanceChecks checks;

	@Autowired
	Ledger ledger;

	@Test
	void theBooksStayRight() throws Exception {
		SettlementFixtures fixtures = new SettlementFixtures(mvc, db, tokens, tx, settlement);
		fixtures.onlyRidesFromNowOn();
		checks.run();
		List<UUID> drivers = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			drivers.add(fixtures.driver().id());
		}
		Map<UUID, AtomicLong> charged = drivers.stream().collect(Collectors.toMap(id -> id, id -> new AtomicLong()));
		Map<UUID, AtomicLong> received = drivers.stream().collect(Collectors.toMap(id -> id, id -> new AtomicLong()));
		Map<String, AtomicInteger> done = new ConcurrentHashMap<>();
		AtomicInteger total = new AtomicInteger();
		AtomicBoolean over = new AtomicBoolean();
		long end = System.nanoTime() + TIME.toNanos();

		List<Callable<Void>> tasks = new ArrayList<>();
		for (int i = 0; i < THREADS; i++) {
			tasks.add(() -> {
				var random = ThreadLocalRandom.current();
				while (System.nanoTime() < end || total.get() < LEAST) {
					UUID driver = drivers.get(random.nextInt(drivers.size()));
					int what = random.nextInt(100);
					String kind;
					try {
						if (what < 50) {
							kind = "ride";
							long commission = random.nextLong(1, 30_000);
							fixtures.settled(driver, commission);
							charged.get(driver).addAndGet(commission);
						}
						else if (what < 70) {
							kind = "payment";
							long amount = random.nextLong(1, 60_000);
							act(() -> accounts.settleManually(decision(), driver, Money.etb(amount)));
							received.get(driver).addAndGet(amount);
						}
						else if (what < 82) {
							kind = "reversal";
							UUID liability = anyLiability(driver);
							if (liability != null) {
								act(() -> accounts.reverse(decision(), liability));
							}
						}
						else if (what < 86) {
							kind = "write-off";
							UUID liability = anyLiability(driver);
							if (liability != null) {
								act(() -> accounts.writeOff(decision(), liability));
							}
						}
						else if (what < 91) {
							kind = "override";
							Instant until = random.nextBoolean() ? null : Instant.now().plusMillis(random.nextLong(200, 3_000));
							act(() -> accounts.override(decision(), driver, until));
						}
						else if (what < 94) {
							kind = "limits";
							UUID whose = random.nextBoolean() ? null : driver;
							act(() -> accounts.setLimits(decision(), whose,
									new Limits(random.nextInt(1, 15), Money.etb(random.nextLong(1_000, 200_000)))));
						}
						else {
							kind = "booking";
							act(() -> eligibility.mayTakeCash(driver));
						}
					}
					catch (ApiException ex) {
						// Closed by another thread in the meantime.
						kind = "refused " + ex.code();
					}
					done.computeIfAbsent(kind, key -> new AtomicInteger()).incrementAndGet();
					total.incrementAndGet();
				}
				over.set(true);
				return null;
			});
		}
		tasks.add(() -> {
			while (!over.get()) {
				assertThat(checks.run().lastRun().findings()).as("while everything is moving").isEmpty();
				done.computeIfAbsent("checks", key -> new AtomicInteger()).incrementAndGet();
				Thread.sleep(200);
			}
			return null;
		});
		try {
			RideFixtures.together(tasks);
		}
		finally {
			act(() -> accounts.setLimits(decision(), null, new Limits(10, Money.etb(100_000))));
		}
		System.out.println("Soak: " + total + " operations " + done);

		assertThat(checks.run().lastRun().findings()).isEmpty();
		for (UUID driver : drivers) {
			// What was charged is still owed, was paid, or was taken back; what came in paid for rides or is prepaid.
			long owed = ledger.balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE, driver).amountMinor();
			long prepaid = ledger.balance(LedgerAccount.DRIVER_PREPAID_BALANCE, driver).amountMinor();
			long takenBack = sum("SELECT coalesce(sum(amount_minor), 0)::bigint FROM settlement.commission_liabilities "
					+ "WHERE status = 'REVERSED' AND driver_id = ?", driver)
					+ sum("SELECT coalesce(sum(reduced_minor), 0)::bigint FROM settlement.commission_liabilities "
							+ "WHERE status = 'WRITTEN_OFF' AND driver_id = ?", driver);
			assertThat(owed - prepaid).isEqualTo(charged.get(driver).get() - received.get(driver).get() - takenBack);
			assertThat(owed == 0 || prepaid == 0).as("nobody owes and has a prepaid balance").isTrue();
		}
		assertThat(total.get()).isGreaterThanOrEqualTo(LEAST);
	}

	private void act(Runnable change) {
		tx.executeWithoutResult(status -> change.run());
	}

	private long sum(String sql, UUID driver) {
		return db.resultQuery(sql, driver).fetchOne(0, Long.class);
	}

	private UUID anyLiability(UUID driver) {
		return db.resultQuery("SELECT id FROM settlement.commission_liabilities WHERE driver_id = ? "
				+ "AND status NOT IN ('REVERSED', 'WRITTEN_OFF') ORDER BY random() LIMIT 1", driver).fetchOne(0, UUID.class);
	}

}
