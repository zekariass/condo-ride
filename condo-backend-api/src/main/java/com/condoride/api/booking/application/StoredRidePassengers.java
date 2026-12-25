package com.condoride.api.booking.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.ride.application.RidePassengers;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;

@Service
class StoredRidePassengers implements RidePassengers {

	private final BookingStore bookings;

	StoredRidePassengers(BookingStore bookings) {
		this.bookings = bookings;
	}

	@Override
	public List<UUID> notResolvedAt(UUID rideId, int stopSeq) {
		return bookings.confirmedUpTo(rideId, stopSeq);
	}

	@Override
	public Count count(UUID rideId) {
		List<BookingsRecord> booked = bookings.onRide(rideId, Set.of(BookingStatus.CONFIRMED, BookingStatus.BOARDED));
		return new Count(booked.stream().mapToInt(BookingsRecord::getSeats).sum(),
				booked.stream().mapToLong(BookingsRecord::getFareTotalMinor).sum(),
				booked.stream()
					.filter(booking -> BookingStatus.BOARDED.name().equals(booking.getStatus()))
					.mapToInt(BookingsRecord::getSeats)
					.sum());
	}

	@Override
	public boolean mayFollow(UUID rideId, UUID userId) {
		return bookings.hasActive(rideId, userId);
	}

}
