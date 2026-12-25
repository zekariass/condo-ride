package com.condoride.api.ledger.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.ledger.infrastructure.LedgerStore;

import org.springframework.stereotype.Service;

/**
 * What must always hold (payments document §10). The database enforces the first and the code the second; asking again
 * finds what went around both. Nothing here repairs anything.
 */
@Service
public class LedgerChecks {

	private final LedgerStore store;

	LedgerChecks(LedgerStore store) {
		this.store = store;
	}

	/** Journals with fewer than two postings, or whose debits and credits differ in some currency. */
	public List<UUID> unbalancedJournals() {
		return store.unbalancedJournals();
	}

	/** Accounts whose balance is not the sum of their postings, or below zero although it must not be. */
	public List<UUID> wrongBalances() {
		return store.wrongBalances();
	}

}
