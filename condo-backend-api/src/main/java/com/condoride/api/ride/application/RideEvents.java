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

	/** Boarding is open and the vehicle is on its way to the first stop. By the driver, or by the system shortly before. */
	public record RideReadyToDepart(UUID eventId, UUID rideId, UUID driverId, Instant at) {
	}

	public record RideStarted(UUID eventId, UUID rideId, UUID driverId, UUID routeVersionId,
			boolean enRouteBookingEnabled, Instant at) {
	}

	/** The vehicle has left this stop behind, by the driver's word or by its position. */
	public record RideStopPassed(UUID eventId, UUID rideId, int stopSeq, Instant at) {
	}

	/** Every booking is completed, cancelled or a no-show, and cash is recorded. */
	public record RideCompleted(UUID eventId, UUID rideId, UUID driverId, Instant at) {
	}

	/** @param reasonCode MINIMUM_NOT_REACHED or NOT_STARTED */
	public record RideNotOperated(UUID eventId, UUID rideId, UUID driverId, RideStatus from, String reasonCode,
			Instant at) {
	}

	/** The driver ended a recurring schedule for good; rides it has published stay. */
	public record ScheduleEnded(UUID eventId, UUID scheduleId, UUID driverId, Instant at) {
	}

}
