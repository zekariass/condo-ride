package com.condoride.api.ride.application;

import java.time.Clock;
import java.util.UUID;

import com.condoride.api.ride.infrastructure.JoinPauseStore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import org.springframework.stereotype.Service;

/**
 * The driver's own switch (technical design §8.3): offline, nobody new can ask to join a ride on its way. It changes
 * nothing about published rides, bookings and requests that were sent before.
 */
@Service
public class DriverAvailability {

	private final JoinPauseStore pauses;

	private final Clock clock;

	DriverAvailability(JoinPauseStore pauses, Clock clock) {
		this.pauses = pauses;
		this.clock = clock;
	}

	public Availability of(UUID driverId) {
		return new Availability(!pauses.paused(driverId));
	}

	public Availability change(UUID driverId, boolean online) {
		if (online) {
			pauses.resume(driverId);
		}
		else {
			pauses.pause(driverId, clock.instant());
		}
		return new Availability(online);
	}

	@Schema(name = "DriverAvailability")
	public record Availability(@Schema(
			description = "Passengers may ask to join my rides on their way; published rides can be booked either way") @NotNull Boolean online) {
	}

}
