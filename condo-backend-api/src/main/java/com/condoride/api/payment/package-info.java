/**
 * Payment intents, provider adapters, provider events, refunds, payouts and provider settlement imports.
 * Owns the {@code payment} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Payments")
package com.condoride.api.payment;

import org.springframework.modulith.ApplicationModule;
