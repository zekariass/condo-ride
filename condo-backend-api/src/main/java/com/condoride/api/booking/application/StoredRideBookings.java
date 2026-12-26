package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;

import org.springframework.stereotype.Service;

@Service
class StoredRideBookings implements RideBookings {

	private static final Confirmed NONE = new Confirmed(0, 0);

	private final BookingStore bookings;

	StoredRideBookings(BookingStore bookings) {
		this.bookings = bookings;
	}

	@Override
	public Map<UUID, Confirmed> confirmed(Collection<UUID> rideIds) {
		Map<UUID, Confirmed> stored = bookings.confirmed(rideIds);
		Map<UUID, Confirmed> all = new HashMap<>();
		rideIds.forEach(id -> all.put(id, stored.getOrDefault(id, NONE)));
		return all;
	}

	@Override
	public boolean hasBooking(UUID rideId, UUID passengerId) {
		return bookings.exists(rideId, passengerId);
	}

	@Override
	public Map<UUID, Set<UUID>> everBooked(Collection<UUID> passengerIds, Collection<UUID> rideIds) {
		return passengerIds.isEmpty() || rideIds.isEmpty() ? Map.of() : bookings.everBooked(passengerIds, rideIds);
	}

	@Override
	public Map<UUID, List<Journey>> journeysMade(Collection<UUID> passengerIds, Instant from, Instant to) {
		return passengerIds.isEmpty() ? Map.of() : bookings.journeysMade(passengerIds, from, to);
	}

	@Override
	public List<PastTrip> pastTrips(UUID passengerId, Instant since, int limit) {
		return bookings.pastTrips(passengerId, since, limit);
	}

	@Override
	public Map<UUID, List<Journey>> journeys(Collection<UUID> passengerIds, Instant from, Instant to) {
		return passengerIds.isEmpty() ? Map.of() : bookings.journeys(passengerIds, from, to);
	}

}
