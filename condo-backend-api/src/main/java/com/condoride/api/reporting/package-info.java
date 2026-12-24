/**
 * Read models and aggregates for analytics, and regulatory exports with access logging.
 * Owns the {@code reporting} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Reporting")
package com.condoride.api.reporting;

import org.springframework.modulith.ApplicationModule;
