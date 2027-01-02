package com.condoride.api.settlement.application.finance;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code condoride.finance.*}: transfers that finance staff record, and their receipts.
 *
 * @param uploadUrlTtl how long a presigned upload URL works
 * @param viewUrlTtl how long a link to the evidence works
 * @param refundAloneUpToMinor a larger refund needs a second person
 */
@Validated
@ConfigurationProperties("condoride.finance")
public record FinanceProperties(@NotNull Duration uploadUrlTtl, @NotNull Duration viewUrlTtl,
		@NotNull Limit uploadsPerStaff, @PositiveOrZero long refundAloneUpToMinor) {
}
