package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Events of the ride module, published in the transaction of the change (outbox, technical design §11.1). They carry
 * ids and codes only: never what a driver typed.
 */
public final class RideEvents {

	private RideEvents() {
	}

	/** @param scheduleId {@code null} for a ride the driver published by hand */
	public record RidePublished(UUID eventId, UUID rideId, UUID driverId, UUID routeVersionId, Instant departureAt,
			UUID scheduleId, Instant at) {
	}

	/**
	 * @param from the status before
	 * @param reasonCode DRIVER_CANCELLED, DRIVER_SUSPENDED or DRIVER_DEACTIVATED
	 */
	public record RideCancelled(UUID eventId, UUID rideId, UUID driverId, RideStatus from, String reasonCode,
			Instant at) {
	}

}
