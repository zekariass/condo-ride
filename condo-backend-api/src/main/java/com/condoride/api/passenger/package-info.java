/**
 * Passenger profile, saved places, saved routes and alerts, trusted contacts and reliability.
 * Owns the {@code passenger} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Passenger")
package com.condoride.api.passenger;

import org.springframework.modulith.ApplicationModule;
