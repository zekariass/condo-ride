/**
 * Users, roles, OTP, sessions, devices, consents and staff users.
 * Owns the {@code identity} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Identity")
package com.condoride.api.identity;

import org.springframework.modulith.ApplicationModule;
