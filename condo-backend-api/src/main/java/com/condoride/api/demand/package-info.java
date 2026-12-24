/**
 * Searches, route alert matching and demand analytics.
 * Owns the {@code demand} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Demand")
package com.condoride.api.demand;

import org.springframework.modulith.ApplicationModule;
