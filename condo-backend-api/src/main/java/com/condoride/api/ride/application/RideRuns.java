package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A ride on its way, for other modules (technical design §8.1, §8.3, §15): where the vehicle is, when it reaches each
 * stop, and the driver's steps that depend on bookings.
 *
 * <p>Methods that change something require an active transaction in which the caller has locked the ride with
 * {@link Rides#lock}.
 */
public interface RideRuns {

	/** By ride id; rides that are neither READY_TO_DEPART nor IN_PROGRESS, and unknown ids, are left out. */
	Map<UUID, Progress> progress(Collection<UUID> rideIds);

	/**
	 * The vehicle reached a stop. Repeating it, or reporting it after the vehicle has left, changes nothing.
	 *
	 * @param at when it happened, by the driver's phone, already checked for plausibility
	 */
	void arrived(UUID rideId, int stopSeq, Instant at);

	/**
	 * The vehicle left a stop: this stop and every one before it are behind it from now on. Publishes
	 * {@link RideEvents.RideStopPassed} for each stop that was not passed yet. Repeating it changes nothing.
	 */
	void departed(UUID rideId, int stopSeq, Instant at);

	/** IN_PROGRESS → COMPLETED with history and event. The caller has made sure that no booking is left open. */
	void complete(UUID rideId, UUID driverId, Instant at);

	/**
	 * @param startedAt {@code null} before the ride starts
	 * @param position the last known one, or {@code null}
	 * @param stops every stop of the ride, in order
	 */
	record Progress(UUID rideId, RideStatus status, Instant startedAt, Position position, List<StopProgress> stops) {
	}

	/**
	 * @param offsetM along the route, never less than before
	 * @param stale older than {@code en-route.max-location-age}: reachability cannot be judged from it
	 */
	record Position(double lat, double lng, Integer headingDeg, Instant recordedAt, int offsetM, boolean stale) {
	}

	/**
	 * @param passed the vehicle has left it, or is measurably beyond it
	 * @param eta when the vehicle gets there; {@code null} once it has arrived or passed
	 * @param approximate the time is planned, or comes from straight lines, not from the road network
	 * @param waitsUntil from when a missing passenger may be marked a no-show: grace period after the arrival, and
	 * never before the planned departure plus the grace period; {@code null} until the vehicle arrives
	 */
	record StopProgress(int seq, UUID placeId, boolean passed, Instant arrivedAt, Instant departedAt, Instant eta,
			boolean approximate, Instant waitsUntil) {
	}

}
