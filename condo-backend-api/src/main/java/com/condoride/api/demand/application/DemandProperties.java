package com.condoride.api.demand.application;

import java.time.Duration;

import com.condoride.api.demand.domain.Ranking.Weights;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Search settings ({@code condoride.demand}).
 *
 * @param newlyPublished the NEW tab: published this long ago at most
 * @param departingSoon the DEPARTING_SOON tab: departing within this time; SCHEDULED is everything later
 * @param defaultWalkMeters used when the passenger gives no {@code maxWalkMeters}
 * @param walkDetourFactor walking distance = straight line × this
 * @param maxSections the most pickup and drop-off pairs read for one search, nearest to the wanted time first
 * @param maxResults the most rides one search can page through
 * @param searchRetention how long searches are kept
 */
@Validated
@ConfigurationProperties("condoride.demand")
public record DemandProperties(@NotNull Duration newlyPublished, @NotNull Duration departingSoon,
		@Min(0) @Max(2000) int defaultWalkMeters, @DecimalMin("1.0") double walkDetourFactor, @Min(1) int maxSections,
		@Min(1) @Max(500) int maxResults, @NotNull Limit searchesPerUser, @NotNull Duration searchRetention,
		@NotNull Weights weights) {

}
