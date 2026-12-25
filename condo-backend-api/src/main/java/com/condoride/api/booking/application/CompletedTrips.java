package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;

/** Which trips a passenger may rate (API specification §2.4). */
@Service
public class CompletedTrips {

	private final BookingStore bookings;

	private final Rides rides;

	private final BookingProperties properties;

	private final Clock clock;

	CompletedTrips(BookingStore bookings, Rides rides, BookingProperties properties, Clock clock) {
		this.bookings = bookings;
		this.rides = rides;
		this.properties = properties;
		this.clock = clock;
	}

	/** Empty for an unknown booking and for somebody else's. */
	public Optional<Trip> find(UUID passengerId, UUID bookingId) {
		return bookings.find(bookingId)
			.filter(booking -> booking.getBookerUserId().equals(passengerId))
			.map(booking -> new Trip(bookingId, rides.find(booking.getRideId()).orElseThrow().driverId(),
					completed(booking), ratable(booking)));
	}

	/** Completed and still in time; whether it was rated already is not looked at. */
	boolean ratable(BookingsRecord booking) {
		return completed(booking) && clock.instant().isBefore(rateUntil(booking));
	}

	private static boolean completed(BookingsRecord booking) {
		return BookingStatus.COMPLETED.name().equals(booking.getStatus());
	}

	private Instant rateUntil(BookingsRecord booking) {
		return booking.getDroppedOffAt().plus(properties.ratingWindow());
	}

	/** @param ratable completed, and not too long ago to rate it */
	public record Trip(UUID bookingId, UUID driverId, boolean completed, boolean ratable) {
	}

}
