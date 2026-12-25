package com.condoride.api.ride.application;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Joining a ride on its way ({@code condoride.ride.en-route}, technical design §8.3).
 *
 * @param minPickupLead a request needs the vehicle to be at least this far from the pickup
 * @param maxLocationAge an older position is stale: nobody can tell what is still reachable
 */
@Validated
@ConfigurationProperties("condoride.ride.en-route")
public record EnRouteProperties(@NotNull Duration minPickupLead, @NotNull Duration maxLocationAge) {

}
