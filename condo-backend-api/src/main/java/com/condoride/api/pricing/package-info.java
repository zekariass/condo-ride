/**
 * Fare tables, distance rules, directional pricing, commission rules, quotes, driver earnings estimates and policies.
 * Owns the {@code pricing} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Pricing")
package com.condoride.api.pricing;

import org.springframework.modulith.ApplicationModule;
