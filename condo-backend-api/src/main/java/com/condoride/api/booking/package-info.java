/**
 * Bookings, travellers, segment allocations, seat holds, recurring seat bookings, boarding and attendance.
 * Owns the {@code booking} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Bookings")
package com.condoride.api.booking;

import org.springframework.modulith.ApplicationModule;
