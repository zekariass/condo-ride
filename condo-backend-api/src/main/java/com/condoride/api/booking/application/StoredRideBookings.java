package com.condoride.api.booking.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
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

}
