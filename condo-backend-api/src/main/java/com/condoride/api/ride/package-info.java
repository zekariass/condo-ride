/**
 * Recurring schedules, rides, collection and service locations, ride stops, segment inventory, ride lifecycle and location trail.
 * Owns the {@code ride} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Rides")
package com.condoride.api.ride;

import org.springframework.modulith.ApplicationModule;
