/**
 * Vehicle categories, vehicles, owner authorisations and approved capacity.
 * Owns the {@code fleet} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Fleet")
package com.condoride.api.fleet;

import org.springframework.modulith.ApplicationModule;
