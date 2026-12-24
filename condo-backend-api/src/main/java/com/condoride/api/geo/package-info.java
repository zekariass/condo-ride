/**
 * Communities, places and hubs, pickup zones, aliases, service areas, routes, route versions and ordered route locations; routing and geocoding adapters.
 * Owns the {@code geo} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Geography")
package com.condoride.api.geo;

import org.springframework.modulith.ApplicationModule;
