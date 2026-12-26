package com.condoride.api.demand.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.booking.application.RideBookings.Journey;
import com.condoride.api.demand.application.OfferedSections.Offered;

/**
 * What some passengers have to do with rides already: nobody is told about a ride of their own, one they booked before
 * (and perhaps cancelled), or one at a time when they travel anyway.
 */
record PassengerPlans(Map<UUID, Set<UUID>> everBooked, Map<UUID, List<Journey>> journeys) {

	static PassengerPlans of(RideBookings bookings, Collection<UUID> passengerIds, Collection<Offered> offered) {
		if (offered.isEmpty()) {
			return new PassengerPlans(Map.of(), Map.of());
		}
		Instant from = offered.stream().map(Offered::pickupAt).min(Instant::compareTo).orElseThrow();
		Instant to = offered.stream().map(Offered::dropoffAt).max(Instant::compareTo).orElseThrow();
		return new PassengerPlans(
				bookings.everBooked(passengerIds, offered.stream().map(Offered::rideId).distinct().toList()),
				bookings.journeys(passengerIds, from, to));
	}

	boolean allow(UUID passengerId, Offered offered) {
		return !offered.section().ride().driverId().equals(passengerId)
				&& !everBooked.getOrDefault(passengerId, Set.of()).contains(offered.rideId())
				&& journeys.getOrDefault(passengerId, List.of())
					.stream()
					.noneMatch(journey -> journey.overlaps(offered.pickupAt(), offered.dropoffAt()));
	}

}
