/**
 * Ratings, support cases, incidents, SOS, trip-share links and disputes.
 * Owns the {@code safety} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Safety")
package com.condoride.api.safety;

import org.springframework.modulith.ApplicationModule;
