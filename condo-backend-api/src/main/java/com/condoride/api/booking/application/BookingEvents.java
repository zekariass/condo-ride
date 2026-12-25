package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.CancelledBy;

/**
 * Events of the booking module, published in the transaction of the change (outbox, technical design §11.1). They
 * carry ids and codes only: never a PIN, a QR payload or what a passenger typed.
 */
public final class BookingEvents {

	private BookingEvents() {
	}

	public record BookingConfirmed(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, int seats, Instant at) {
	}

	/**
	 * @param from the status before
	 * @param reasonCode PASSENGER_CANCELLED, or the reason code of the ride's cancellation
	 */
	public record BookingCancelled(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, BookingStatus from,
			CancelledBy cancelledBy, String reasonCode, Instant at) {
	}

	/** @param from HELD (not paid in time) or PENDING_DRIVER_APPROVAL (the driver did not answer) */
	public record BookingExpired(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, BookingStatus from,
			Instant at) {
	}

}
