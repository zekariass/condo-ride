package com.condoride.api.ride.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Settings of a ride that is getting ready or on its way ({@code condoride.ride.run}); application.yaml explains each.
 *
 * @param gracePeriods by vehicle category code
 */
@Validated
@ConfigurationProperties("condoride.ride.run")
public record RideRunProperties(@NotNull Duration readyBefore, @NotNull Duration autoReadyBefore,
		@NotNull Duration startBefore, @NotNull Duration notStartedAfter, @NotNull Duration recentPosition,
		@NotNull Duration overdueAfter, @NotNull Map<String, Duration> gracePeriods,
		@NotNull Duration defaultGracePeriod, @NotNull Duration pointsMaxAge, @NotNull Duration pointsMaxAhead,
		@Min(1) int maxAccuracyM, @NotNull Duration trailInterval, @NotNull Duration trailRetention,
		@NotNull Duration positionTtl, @Min(1) int lineDistanceM, @Min(0) int passedBeyondM, @Min(1) int maxSpeedMps,
		@NotNull Duration estimateInterval, @NotNull Duration stopDwell, @NotNull Duration lateStartAfter,
		@NotNull Duration stalePositionAfter, @NotNull Limit locationsPerDriver, @NotNull Limit livePerUser) {

	Duration gracePeriod(String vehicleCategoryCode) {
		return gracePeriods.getOrDefault(vehicleCategoryCode, defaultGracePeriod);
	}

	boolean mayGetReady(RideStatus status, Instant departureAt, Instant now) {
		return status == RideStatus.PUBLISHED && !now.isBefore(departureAt.minus(readyBefore));
	}

	boolean mayStart(RideStatus status, Instant departureAt, Instant now) {
		return RideStatus.NOT_STARTED.contains(status) && !now.isBefore(departureAt.minus(startBefore));
	}

}
