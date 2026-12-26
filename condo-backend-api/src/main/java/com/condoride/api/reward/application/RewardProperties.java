package com.condoride.api.reward.application;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Rewards ({@code condoride.rewards}, technical design §14).
 *
 * @param claimWithin of signing up: after that nobody counts as a new passenger
 * @param claimsPerUser how often somebody may try invitation codes
 */
@Validated
@ConfigurationProperties("condoride.rewards")
public record RewardProperties(@NotNull Duration claimWithin, @NotNull Limit claimsPerUser) {
}
