package com.condoride.api.settlement.application.finance;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code condoride.finance.*}: evidence for transfers that finance staff record.
 *
 * @param uploadUrlTtl how long a presigned upload URL works
 * @param viewUrlTtl how long a link to the evidence works
 */
@Validated
@ConfigurationProperties("condoride.finance")
public record FinanceProperties(@NotNull Duration uploadUrlTtl, @NotNull Duration viewUrlTtl,
		@NotNull Limit uploadsPerStaff) {
}
