package com.condoride.api.booking.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.Rides;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;

/** Trips that passengers made and paid for, in whatever way: what rewards are given for. */
@Service
public class PaidTrips {

	private final BookingStore bookings;

	private final Rides rides;

	PaidTrips(BookingStore bookings, Rides rides) {
		this.bookings = bookings;
		this.rides = rides;
	}

	/** Of a completed ride. */
	public List<PaidTrip> on(UUID rideId) {
		return bookings.onRide(rideId, Set.of(BookingStatus.COMPLETED))
			.stream()
			.filter(PaidTrips::paid)
			.map(booking -> new PaidTrip(booking.getId(), booking.getBookerUserId(), booking.getSeats(),
					new Money(booking.getFareTotalMinor(), booking.getCurrency())))
			.toList();
	}

	/** How many rides this passenger was carried on and paid for, without those of one driver. */
	public int count(UUID passengerId, UUID exceptDriverId) {
		List<UUID> made = bookings.ridesMade(passengerId, true);
		return (int) rides.findAll(made).values().stream().filter(ride -> !ride.driverId().equals(exceptDriverId)).count();
	}

	/** Whether this passenger was ever carried, paid for or not. */
	public boolean hasTravelled(UUID passengerId) {
		return !bookings.ridesMade(passengerId, false).isEmpty();
	}

	private static boolean paid(BookingsRecord booking) {
		return CashCollectionStatus.COLLECTED.name().equals(booking.getCashCollectionStatus())
				|| PaymentStatus.PAID.name().equals(booking.getPaymentStatus());
	}

	/** @param fare of all seats */
	public record PaidTrip(UUID bookingId, UUID passengerId, int seats, Money fare) {
	}

}
