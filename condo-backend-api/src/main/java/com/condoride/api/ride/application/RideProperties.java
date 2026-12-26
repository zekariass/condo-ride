package com.condoride.api.ride.application;

import java.time.Duration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Ride settings ({@code condoride.ride}).
 *
 * @param publishHorizon how far ahead a ride may depart
 * @param turnaroundBuffer free time a driver and a vehicle need between a planned arrival and the next departure
 * @param bookingCutoffMinutes usual default, which staff can change ({@link RideRules}): advance booking closes this long
 * before departure
 * @param maxBookingCutoffMinutes the longest cutoff a driver may choose
 * @param conditionalDecisionBefore default: a conditional departure is decided this long before departure
 * @param generationDays recurring schedules get their rides this many days ahead
 */
@Validated
@ConfigurationProperties("condoride.ride")
public record RideProperties(@NotNull Duration publishHorizon, @NotNull Duration turnaroundBuffer,
		@Min(0) int bookingCutoffMinutes, @Min(0) @Max(10_080) int maxBookingCutoffMinutes,
		@NotNull Duration conditionalDecisionBefore, @Min(1) @Max(30) int generationDays) {

}
