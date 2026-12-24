/**
 * Ride earnings, cash commission liabilities, allocations, cash positions and cash eligibility.
 * Owns the {@code settlement} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Settlement")
package com.condoride.api.settlement;

import org.springframework.modulith.ApplicationModule;
