package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;

/** A passenger's part of a ride, for those who follow it: a shared trip, a call for help. */
@Service
public class FollowedTrips {

	private final BookingStore bookings;

	FollowedTrips(BookingStore bookings) {
		this.bookings = bookings;
	}

	public Optional<Trip> find(UUID bookingId) {
		return bookings.find(bookingId).map(FollowedTrips::trip);
	}

	/**
	 * What this passenger has, or last had, to do with the ride: the active booking, otherwise the newest one. One that
	 * the driver never confirmed does not count.
	 */
	public Optional<Trip> latest(UUID passengerId, UUID rideId) {
		return bookings.latestConfirmed(passengerId, rideId).map(FollowedTrips::trip);
	}

	private static Trip trip(BookingsRecord row) {
		return new Trip(row.getId(), row.getCode(), row.getRideId(), row.getBookerUserId(),
				BookingStatus.valueOf(row.getStatus()), row.getSeats(), row.getPickupSeq(), row.getPickupPlaceId(),
				row.getPickupAt(), row.getDropoffSeq(), row.getDropoffPlaceId(), row.getDropoffAt(), row.getBoardedAt(),
				row.getDroppedOffAt());
	}

	/** @param pickupAt planned, like {@code dropoffAt} */
	public record Trip(UUID bookingId, String code, UUID rideId, UUID passengerId, BookingStatus status, int seats,
			int pickupSeq, UUID pickupPlaceId, Instant pickupAt, int dropoffSeq, UUID dropoffPlaceId, Instant dropoffAt,
			Instant boardedAt, Instant droppedOffAt) {

		/** Going to happen, or happening. */
		public boolean underWay() {
			return status == BookingStatus.CONFIRMED || status == BookingStatus.BOARDED;
		}

	}

}
