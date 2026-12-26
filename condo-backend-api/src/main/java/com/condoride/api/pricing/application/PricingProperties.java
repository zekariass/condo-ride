package com.condoride.api.pricing.application;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param quoteTtl how long a passenger may book at a quoted price
 * @param publicViewsPerAddress how often one address may read the routes of the website; many phones share one
 */
@Validated
@ConfigurationProperties("condoride.pricing")
public record PricingProperties(@NotNull Duration quoteTtl, @NotNull Limit publicViewsPerAddress) {
}
