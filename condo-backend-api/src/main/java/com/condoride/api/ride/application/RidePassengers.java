package com.condoride.api.ride.application;

import java.util.List;
import java.util.UUID;

/**
 * What the ride module has to know about passengers. The booking module implements it, because rides never depend on
 * bookings. Called with the ride locked where a decision hangs on the answer.
 */
public interface RidePassengers {

	/** Bookings that are CONFIRMED and get on at {@code stopSeq} or before: neither boarded nor a no-show. */
	List<UUID> notResolvedAt(UUID rideId, int stopSeq);

	Count count(UUID rideId);

	/** Whether this person has a booking that holds a seat on the ride, also one waiting for the driver's answer. */
	boolean mayFollow(UUID rideId, UUID userId);

	/**
	 * @param passengers travellers with a CONFIRMED or BOARDED booking, one per seat
	 * @param revenueMinor their fares in santim, before platform discounts
	 * @param boarded travellers on board
	 */
	record Count(int passengers, long revenueMinor, int boarded) {
	}

}
