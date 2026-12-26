package com.condoride.api.booking.application;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * "Leave now" reminders ({@code condoride.booking.reminders}, technical design §16).
 *
 * @param leaveBuffer the passenger is at the stop this long before the vehicle
 * @param latest a reminder that is later than this is not sent any more
 * @param lookAhead bookings that board within this time are looked at; longer than the longest walk and the buffer
 */
@Validated
@ConfigurationProperties("condoride.booking.reminders")
public record ReminderProperties(@NotNull Duration leaveBuffer, @NotNull Duration latest,
		@NotNull Duration lookAhead) {
}
