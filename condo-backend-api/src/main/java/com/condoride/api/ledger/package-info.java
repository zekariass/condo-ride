/**
 * Accounts, journals, postings, balances and holds.
 * Owns the {@code ledger} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Ledger")
package com.condoride.api.ledger;

import org.springframework.modulith.ApplicationModule;
