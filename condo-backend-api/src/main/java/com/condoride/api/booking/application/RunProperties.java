package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Bookings on the day of the ride ({@code condoride.booking.run}, technical design §8.2, §8.3).
 *
 * @param maxClockAhead a driver's phone may be this much ahead of the server
 * @param earliestBeforeDeparture nothing on a ride happens earlier than this before its departure
 * @param noShowDistanceM a no-show recorded further from the stop is flagged
 * @param codeTries wrong PINs or QR codes per booking; afterwards only MANUAL boarding is left
 * @param minPickupLead a passenger may ask to join when the vehicle needs at least this long to the pickup
 * @param driverResponse how long the driver may take to answer
 * @param answerLead the answer comes at least this long before the vehicle reaches the pickup
 */
@Validated
@ConfigurationProperties("condoride.booking.run")
public record RunProperties(@NotNull Duration maxClockAhead, @NotNull Duration earliestBeforeDeparture,
		@Min(1) int noShowDistanceM, @Min(1) int codeTries, @NotNull Duration minPickupLead,
		@NotNull Duration driverResponse, @NotNull Duration answerLead) {

	/** Whether something on a ride can have happened at this time, as a phone says. */
	boolean plausible(Instant recordedAt, Instant departureAt, Instant now) {
		return !recordedAt.isAfter(now.plus(maxClockAhead))
				&& !recordedAt.isBefore(departureAt.minus(earliestBeforeDeparture));
	}

}
