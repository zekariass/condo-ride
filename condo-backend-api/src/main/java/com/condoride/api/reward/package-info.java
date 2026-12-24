/**
 * Driver programmes, progress, awards and waivers; passenger campaigns, promo lots and referrals.
 * Owns the {@code reward} schema (technical design §6.1, §6.3). Other modules call it only through
 * {@code application} or its events.
 */
@ApplicationModule(displayName = "Rewards")
package com.condoride.api.reward;

import org.springframework.modulith.ApplicationModule;
