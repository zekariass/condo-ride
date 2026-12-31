package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;

/**
 * Rides and their seats for other modules (technical design §10). Booking decides who gets a seat and remembers the
 * segments it took; this module keeps the count per segment and never lets it pass the capacity.
 *
 * <p>A booking transaction calls {@link #lock}, checks status, cutoff and duplicates, then {@link #reserve}. Always
 * the ride first and segments after it, so transactions wait for each other instead of deadlocking. One that needs
 * several rides locks them in ascending id order.
 */
public interface Rides {

	Optional<Ride> find(UUID rideId);

	/** By ride id, with one query per table; unknown ids are left out. */
	Map<UUID, Ride> findAll(Collection<UUID> rideIds);

	/** Locks the ride until the transaction ends and returns it as it is then. Requires an active transaction. */
	Optional<Ride> lock(UUID rideId);

	/**
	 * Takes {@code seats} on every segment between two stops, or fails with {@code SEATS_UNAVAILABLE} and takes none.
	 * The surrounding transaction is then marked for rollback. Requires an active transaction.
	 *
	 * @param fromStopSeq the pickup stop
	 * @param toStopSeq the drop-off stop, after {@code fromStopSeq}
	 * @return the segments taken, for the booking's allocation rows
	 */
	List<Integer> reserve(UUID rideId, int fromStopSeq, int toStopSeq, int seats);

	/**
	 * Gives back what one {@link #reserve} with the same arguments took. The caller makes sure it happens once, by
	 * calling it only in the transaction whose conditional update ended the booking (technical design §10.2).
	 * Giving back more than is reserved is a bug and fails without changing anything. Requires an active transaction.
	 */
	void release(UUID rideId, int fromStopSeq, int toStopSeq, int seats);

	/**
	 * @param enRouteBookingEnabled whether passengers may ask to join on the way now: allowed for this ride, and its
	 * driver is online
	 * @param blockPickupEnabled whether the driver collects passengers at their block
	 * @param minimumJourneyRevenue and {@code conditionalDeadlineAt}, {@code minimumPassengers}: CONDITIONAL only
	 */
	record Ride(UUID id, UUID driverId, UUID vehicleId, String vehicleCategoryCode, UUID routeVersionId,
			String directionType, RideStatus status, Instant departureAt, Instant arrivalAt, Instant bookingCutoffAt,
			int seatsTotal, boolean cashAllowed, boolean digitalAllowed, boolean enRouteBookingEnabled,
			boolean blockPickupEnabled, DepartureCommitment departureCommitment, Integer minimumPassengers, Money minimumJourneyRevenue,
			Instant conditionalDeadlineAt, List<Stop> stops, List<Segment> segments, Instant publishedAt) {
	}

	/**
	 * @param pickup whether this ride collects here ({@code dropoff} likewise), within what the route allows
	 * @param departedAt when the vehicle left the stop behind, or {@code null}
	 */
	record Stop(int seq, UUID placeId, int offsetM, Instant plannedArrivalAt, Instant plannedDepartureAt,
			boolean pickup, boolean dropoff, Instant departedAt) {
	}

	/** Between the stops {@code seq} and {@code seq + 1}. */
	record Segment(int seq, int capacitySeats, int seatsReserved) {

		public int seatsFree() {
			return capacitySeats - seatsReserved;
		}

	}

}
