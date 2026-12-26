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
 * @param alertDaysAhead route alerts only look at rides until the end of this many days after today
 * @param alertSettle how long a ride found for an alert waits for others, so that they become one message
 * @param boardAge how old the demand in peak hours may be that passengers and drivers are shown
 * @param fewestShown passengers and drivers see demand only from this many people on
 * @param promptLead drivers are only asked for departures at least this far ahead
 */
@Validated
@ConfigurationProperties("condoride.demand")
public record DemandProperties(@NotNull Duration newlyPublished, @NotNull Duration departingSoon,
		@Min(0) @Max(2000) int defaultWalkMeters, @DecimalMin("1.0") double walkDetourFactor, @Min(1) int maxSections,
		@Min(1) @Max(500) int maxResults, @NotNull Limit searchesPerUser, @NotNull Duration searchRetention,
		@NotNull Weights weights, @Min(1) @Max(30) int alertDaysAhead, @NotNull Duration alertSettle,
		@NotNull Duration boardAge, @Min(1) int fewestShown, @NotNull Duration promptLead) {

}
