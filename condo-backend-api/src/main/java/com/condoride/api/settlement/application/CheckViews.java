package com.condoride.api.settlement.application;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/** The nightly finance checks, for finance (API specification §2.9). */
public final class CheckViews {

	private CheckViews() {
	}

	/** @param lastRun absent before the first one */
	@Schema(name = "FinanceChecks")
	public record Checks(@Schema(nullable = true) Run lastRun) {
	}

	/** @param ok nothing was found; what was found and repaired counts as found */
	@Schema(name = "FinanceCheckRun")
	public record Run(Instant at, boolean ok, List<Finding> findings) {
	}

	/** @param repaired how many of {@code count}; only cash positions are ever repaired */
	@Schema(name = "FinanceCheckFinding")
	public record Finding(Check check, int count, int repaired) {
	}

	public enum Check {

		/** Journals whose debits and credits differ. */
		JOURNALS_BALANCE,
		/** Accounts whose balance is not the sum of their postings. */
		BALANCES_MATCH_POSTINGS,
		/** Liabilities whose outstanding amount does not follow from what was paid, reversed or written off. */
		LIABILITIES_MATCH_ALLOCATIONS,
		/** Drivers whose commission receivable is not the sum of their open liabilities. */
		RECEIVABLES_MATCH_LIABILITIES,
		/** Drivers whose cash position does not follow from their open liabilities and limits. */
		POSITIONS_MATCH_LIABILITIES,
		/** Completed rides with collected cash but without the right earnings or liability. */
		RIDES_SETTLED,
		/** What is owed to passengers in the books is not the sum of the refunds still to be sent; found once or not. */
		REFUNDS_MATCH_LEDGER

	}

}
