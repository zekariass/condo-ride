/**
 * Passenger and driver of a booking reach each other: chat, and phone numbers around the ride.
 * Owns the {@code contact} schema (technical design §6.1, §15.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Contact")
package com.condoride.api.contact;

import org.springframework.modulith.ApplicationModule;
