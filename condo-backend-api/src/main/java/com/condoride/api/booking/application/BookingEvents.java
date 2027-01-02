package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.BoardingMethod;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.payment.application.PaymentCodes.RefundReason;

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
	 * @param reasonCode PASSENGER_CANCELLED, REPEAT_RELEASED (a day of a repeating booking that paused, ended
	 * or leaves it out), or the reason code of the ride's cancellation
	 */
	public record BookingCancelled(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, BookingStatus from,
			CancelledBy cancelledBy, String reasonCode, Instant at) {
	}

	/** @param from HELD (not paid in time) or PENDING_DRIVER_APPROVAL (not accepted in time) */
	public record BookingExpired(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, BookingStatus from,
			Instant at) {
	}

	/** Somebody asks to join a ride on its way; the seats are held until {@code expiresAt}. */
	public record BookingPendingDriverApproval(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId,
			UUID driverId, int seats, Instant expiresAt, Instant at) {
	}

	/** Followed by {@link BookingConfirmed}: at once for cash, otherwise when the passenger has paid. */
	public record BookingDriverAccepted(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, UUID driverId,
			Instant at) {
	}

	/** Money that a passenger paid online goes back. Somebody still has to send it. */
	public record FareGivenBack(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, RefundReason reason,
			long amountMinor, String currency, Instant at) {
	}

	public record BookingDriverRejected(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, UUID driverId,
			Instant at) {
	}

	/** @param recordedAt when it happened, by the driver's phone; {@code at} is when the server heard of it */
	public record PassengerBoarded(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, int seats,
			BoardingMethod method, boolean offline, Instant recordedAt, Instant at) {
	}

	/** @param flagged somebody should look at it: far from the stop, no location, or the arrival was never recorded */
	public record PassengerNoShow(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, int seats,
			boolean flagged, Instant recordedAt, Instant at) {
	}

	public record PassengerDroppedOff(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, int seats,
			Instant recordedAt, Instant at) {
	}

	/** @param status COLLECTED or NOT_COLLECTED; a later event for the same booking corrects an earlier one */
	public record CashCollectionRecorded(UUID eventId, UUID bookingId, UUID rideId, UUID passengerId, UUID driverId,
			CashCollectionStatus status, long amountMinor, String currency, Instant recordedAt, Instant at) {
	}

}
