/**
 * Driver profile, onboarding, verification cases, documents, availability and presence.
 * Owns the {@code driver} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Driver")
package com.condoride.api.driver;

import org.springframework.modulith.ApplicationModule;
