package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Bookings of rides, for other modules. */
public interface RideBookings {

	/** Bookings that are CONFIRMED or BOARDED, by ride id. Every requested ride has an entry, also without bookings. */
	Map<UUID, Confirmed> confirmed(Collection<UUID> rideIds);

	/** Whether the passenger has, or ever had, a booking on the ride. */
	boolean hasBooking(UUID rideId, UUID passengerId);

	/** Of these rides, the ones each passenger has, or ever had, a booking on; passengers without any are left out. */
	Map<UUID, Set<UUID>> everBooked(Collection<UUID> passengerIds, Collection<UUID> rideIds);

	/**
	 * Active bookings of these passengers that take place at any moment between the two; passengers without any are left
	 * out. Nobody can be on two rides at once (see {@link Journey#overlaps}).
	 */
	Map<UUID, List<Journey>> journeys(Collection<UUID> passengerIds, Instant from, Instant to);

	/** {@link #journeys}, with the ones that have been completed. */
	Map<UUID, List<Journey>> journeysMade(Collection<UUID> passengerIds, Instant from, Instant to);

	/** The passenger's completed bookings since then, the latest first. */
	List<PastTrip> pastTrips(UUID passengerId, Instant since, int limit);

	/** The times are the planned ones. */
	record PastTrip(UUID rideId, UUID pickupPlaceId, UUID dropoffPlaceId, Instant pickupAt, Instant dropoffAt,
			int seats) {
	}

	record Journey(Instant pickupAt, Instant dropoffAt) {

		/** Getting off at the moment the other one collects is fine. */
		public boolean overlaps(Instant otherPickupAt, Instant otherDropoffAt) {
			return pickupAt.isBefore(otherDropoffAt) && dropoffAt.isAfter(otherPickupAt);
		}

	}

	/**
	 * @param passengers travellers, one per booked seat
	 * @param revenueMinor their fares in santim, before platform discounts: what counts for a conditional departure
	 */
	record Confirmed(int passengers, long revenueMinor) {
	}

}
