package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.booking.application.CollectedCommissions;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.ledger.application.LedgerChecks;
import com.condoride.api.payment.application.Refunds;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.settlement.application.CashPositions.Cause;
import com.condoride.api.settlement.application.CashPositions.Reason;
import com.condoride.api.settlement.application.CheckViews.Check;
import com.condoride.api.settlement.application.CheckViews.Checks;
import com.condoride.api.settlement.application.CheckViews.Finding;
import com.condoride.api.settlement.application.CheckViews.Run;
import com.condoride.api.settlement.domain.CashLimits;
import com.condoride.api.settlement.infrastructure.CheckStore;
import com.condoride.api.settlement.infrastructure.EarningsStore;
import com.condoride.api.settlement.infrastructure.EarningsStore.Settled;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.condoride.api.settlement.infrastructure.LiabilityStore.Owed;
import com.condoride.api.settlement.infrastructure.PositionStore;
import com.condoride.jooq.settlement.tables.records.CheckRunsRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;
import org.jooq.JSONB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Whether the books are right (payments document §10): nightly, and when finance asks. Everything is read from one
 * snapshot, so that rides and payments going on meanwhile cannot look like mistakes. A wrong cash position is put right,
 * because it only repeats what the liabilities say; the ledger and the liabilities never are.
 */
@Service
public class FinanceChecks {

	static final int PAGE = 1000;

	/** Enough to start looking. */
	private static final int LOGGED_IDS = 20;

	private static final Logger log = LoggerFactory.getLogger(FinanceChecks.class);

	private final LedgerChecks ledgerChecks;

	private final Ledger ledger;

	private final CashPositions positions;

	private final PositionStore positionStore;

	private final LiabilityStore liabilities;

	private final EarningsStore earnings;

	private final CollectedCommissions collected;

	private final Refunds refunds;

	private final CheckStore runs;

	private final AuditTrail audit;

	private final JsonMapper json;

	private final TransactionTemplate tx;

	private final TransactionTemplate snapshot;

	private final Clock clock;

	FinanceChecks(LedgerChecks ledgerChecks, Ledger ledger, CashPositions positions, PositionStore positionStore,
			LiabilityStore liabilities, EarningsStore earnings, CollectedCommissions collected, Refunds refunds, CheckStore runs,
			AuditTrail audit, JsonMapper json, TransactionTemplate tx, PlatformTransactionManager transactions, Clock clock) {
		this.ledgerChecks = ledgerChecks;
		this.ledger = ledger;
		this.positions = positions;
		this.positionStore = positionStore;
		this.liabilities = liabilities;
		this.earnings = earnings;
		this.collected = collected;
		this.refunds = refunds;
		this.runs = runs;
		this.audit = audit;
		this.json = json;
		this.tx = tx;
		this.snapshot = new TransactionTemplate(transactions);
		this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
		this.snapshot.setReadOnly(true);
		this.clock = clock;
	}

	public Checks latest() {
		return new Checks(runs.latest()
			.map(run -> new Run(run.getFinishedAt(), run.getOk(),
					List.of(json.readValue(run.getFindings().data(), Finding[].class))))
			.orElse(null));
	}

	/** Asked for by finance. */
	public Checks run(UUID staffId) {
		Checks result = run();
		tx.executeWithoutResult(status -> audit
			.record(AuditEntry.staff(staffId, "FINANCE_CHECKS_RUN", "FINANCE_CHECKS", null).after(result.lastRun())));
		return result;
	}

	public Checks run() {
		Instant startedAt = now();
		// Overrides that ended and changed general limits are no mistakes.
		positions.upkeep();
		List<Finding> findings = new ArrayList<>();
		snapshot.executeWithoutResult(status -> {
			found(findings, Check.JOURNALS_BALANCE, ledgerChecks.unbalancedJournals(), 0);
			found(findings, Check.BALANCES_MATCH_POSTINGS, ledgerChecks.wrongBalances(), 0);
			found(findings, Check.LIABILITIES_MATCH_ALLOCATIONS, liabilities.inconsistent(), 0);
			found(findings, Check.RECEIVABLES_MATCH_LIABILITIES, wrongReceivables(), 0);
			found(findings, Check.RIDES_SETTLED, unsettledRides(), 0);
			checkRefunds(findings);
		});
		List<UUID> wrong = snapshot.execute(status -> wrongPositions());
		found(findings, Check.POSITIONS_MATCH_LIABILITIES, wrong, repair(wrong));
		Instant finishedAt = now();
		runs.insert(new CheckRunsRecord().setId(Ids.newId())
			.setStartedAt(startedAt)
			.setFinishedAt(finishedAt)
			.setOk(findings.isEmpty())
			.setFindings(JSONB.valueOf(json.writeValueAsString(findings))));
		return new Checks(new Run(finishedAt, findings.isEmpty(), findings));
	}

	private static void found(List<Finding> findings, Check check, Collection<UUID> ids, int repaired) {
		if (ids.isEmpty()) {
			return;
		}
		log.error("Finance check {} failed for {} (repaired {}): {}", check, ids.size(), repaired,
				ids.stream().limit(LOGGED_IDS).toList());
		findings.add(new Finding(check, ids.size(), repaired));
	}

	private void checkRefunds(List<Finding> findings) {
		Money booked = ledger.balance(LedgerAccount.REFUNDS_PAYABLE);
		Money waiting = refunds.waiting().amount();
		if (!booked.equals(waiting)) {
			log.error("Finance check {} failed: {} in the books, {} to be sent", Check.REFUNDS_MATCH_LEDGER, booked, waiting);
			findings.add(new Finding(Check.REFUNDS_MATCH_LEDGER, 1, 0));
		}
	}

	private List<UUID> wrongReceivables() {
		Map<UUID, Long> balances = ledger.balances(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE);
		Map<UUID, Owed> owed = liabilities.owed();
		return all(balances.keySet(), owed.keySet()).stream()
			.filter(driver -> balances.getOrDefault(driver, 0L) != owed.getOrDefault(driver, Owed.NOTHING).amountMinor())
			.toList();
	}

	private List<UUID> unsettledRides() {
		Instant since = earnings.settledSince();
		List<UUID> wrong = new ArrayList<>();
		UUID after = null;
		do {
			CollectedCommissions.Page page = collected.completedSince(since, after, PAGE);
			Map<UUID, Settled> settled = earnings.settled(page.commissionMinor().keySet());
			page.commissionMinor().forEach((ride, commission) -> {
				if (!new Settled(commission, commission).equals(settled.get(ride))) {
					wrong.add(ride);
				}
			});
			after = page.next();
		}
		while (after != null);
		return wrong;
	}

	private List<UUID> wrongPositions() {
		Map<UUID, Owed> owed = liabilities.owed();
		List<UUID> drivers = all(positionStore.driverIds(), owed.keySet());
		return drivers.stream().filter(driver -> wrong(driver, owed.getOrDefault(driver, Owed.NOTHING))).toList();
	}

	private boolean wrong(UUID driverId, Owed owed) {
		DriverCashPositionsRecord position = positionStore.find(driverId).orElse(null);
		if (position == null) {
			return true;
		}
		Instant now = clock.instant();
		CashLimits limits = positions.limits(driverId);
		boolean overrideEnded = position.getOverrideUntil() != null && !now.isBefore(position.getOverrideUntil());
		return position.getUnsettledRidesCount() != owed.rides() || position.getOutstandingMinor() != owed.amountMinor()
				|| position.getMaxRidesThreshold() != limits.maxRides()
				|| position.getMaxAmountThresholdMinor() != limits.maxAmountMinor()
				// The next upkeep records an override that ended just now.
				|| !overrideEnded && position.getCashEligible() != positions.judge(position, now).eligible();
	}

	/** One driver at a time, looking again under the lock. @return how many are right now */
	private int repair(List<UUID> drivers) {
		int repaired = 0;
		for (UUID driverId : drivers) {
			try {
				tx.executeWithoutResult(status -> {
					DriverCashPositionsRecord position = positions.lock(driverId);
					Owed owed = liabilities.owed(driverId);
					if (wrong(driverId, owed)) {
						position.setUnsettledRidesCount(owed.rides()).setOutstandingMinor(owed.amountMinor());
						positions.save(position, Cause.system(Reason.REPAIRED), true);
					}
				});
				repaired++;
			}
			catch (RuntimeException ex) {
				log.error("Could not repair the cash position of driver {}", driverId, ex);
			}
		}
		return repaired;
	}

	private static List<UUID> all(Collection<UUID> some, Collection<UUID> others) {
		Set<UUID> all = new HashSet<>(some);
		all.addAll(others);
		return all.stream().sorted().toList();
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
