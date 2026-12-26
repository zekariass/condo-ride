package com.condoride.api.booking.application;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Repeating seat bookings ({@code condoride.booking.repeat}).
 *
 * @param noShowLimit so many no-shows in a row pause a repeating booking
 * @param previewsPerPassenger how often a passenger may ask what repeating a ride would book
 */
@Validated
@ConfigurationProperties("condoride.booking.repeat")
public record RepeatProperties(@Min(1) int noShowLimit, @NotNull Limit previewsPerPassenger) {

}
