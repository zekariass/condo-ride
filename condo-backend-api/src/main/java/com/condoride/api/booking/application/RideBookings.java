package com.condoride.api.booking.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Bookings of rides, for other modules. */
public interface RideBookings {

	/** Bookings that are CONFIRMED or BOARDED, by ride id. Every requested ride has an entry, also without bookings. */
	Map<UUID, Confirmed> confirmed(Collection<UUID> rideIds);

	/** Whether the passenger has, or ever had, a booking on the ride. */
	boolean hasBooking(UUID rideId, UUID passengerId);

	/**
	 * @param passengers travellers, one per booked seat
	 * @param revenueMinor their fares in santim, before platform discounts: what counts for a conditional departure
	 */
	record Confirmed(int passengers, long revenueMinor) {
	}

}
