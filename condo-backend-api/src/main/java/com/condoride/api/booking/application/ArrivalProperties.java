package com.condoride.api.booking.application;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * "Your driver is arriving" ({@code condoride.booking.arrival}, technical design §16).
 *
 * @param within the vehicle gets to the passenger in this time
 * @param earliest never sooner than this before the time the passenger was told, however early the vehicle is
 */
@Validated
@ConfigurationProperties("condoride.booking.arrival")
public record ArrivalProperties(@NotNull Duration within, @NotNull Duration earliest) {
}
