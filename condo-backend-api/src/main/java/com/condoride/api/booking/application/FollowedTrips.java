package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;

/** A passenger's part of a ride, for those who follow it: a shared trip, a call for help. */
@Service
public class FollowedTrips {

	private static final Set<BookingStatus> SEATED = Set.of(BookingStatus.CONFIRMED, BookingStatus.BOARDED,
			BookingStatus.COMPLETED);

	private final BookingStore bookings;

	FollowedTrips(BookingStore bookings) {
		this.bookings = bookings;
	}

	public Optional<Trip> find(UUID bookingId) {
		return bookings.find(bookingId).map(FollowedTrips::trip);
	}

	/** By booking id; unknown ids are left out. */
	public Map<UUID, Trip> findAll(Collection<UUID> bookingIds) {
		return bookingIds.isEmpty() ? Map.of()
				: bookings.findAll(bookingIds)
					.stream()
					.map(FollowedTrips::trip)
					.collect(Collectors.toMap(Trip::bookingId, Function.identity()));
	}

	/** @param typed in capitals or not, also without the letters in front */
	public Optional<Trip> byCode(String typed) {
		return Bookings.code(typed).flatMap(bookings::byCode).map(FollowedTrips::trip);
	}

	/**
	 * What this passenger has, or last had, to do with the ride: the active booking, otherwise the newest one. One that
	 * the driver never confirmed does not count.
	 */
	public Optional<Trip> latest(UUID passengerId, UUID rideId) {
		return bookings.latestConfirmed(passengerId, rideId).map(FollowedTrips::trip);
	}

	/** Everybody with a seat on the ride, also those who got off already; in the order of getting on. */
	public List<Trip> onRide(UUID rideId) {
		return bookings.onRide(rideId, SEATED).stream().map(FollowedTrips::trip).toList();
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
