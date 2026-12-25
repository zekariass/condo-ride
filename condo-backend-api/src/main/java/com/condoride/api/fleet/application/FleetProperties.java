package com.condoride.api.fleet.application;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param plateChecksPerDriver vehicle registrations and edits per driver. Each one can tell whether a plate is taken,
 * so the limit also keeps anyone from probing plates in bulk
 */
@Validated
@ConfigurationProperties("condoride.fleet")
public record FleetProperties(@NotNull Limit plateChecksPerDriver) {
}
