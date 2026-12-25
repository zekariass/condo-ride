package com.condoride.api.booking.application;

import java.util.EnumSet;
import java.util.Set;

/** Reservation and attendance of a booking (technical design §8.2). Payment has its own fields. */
public enum BookingStatus {

	HELD, PENDING_DRIVER_APPROVAL, CONFIRMED, BOARDED, COMPLETED, NO_SHOW, CANCELLED, EXPIRED, REJECTED;

	/**
	 * Under way. These bookings hold seats, and so does a COMPLETED one: it keeps its allocations, so that a past ride
	 * shows how full it was.
	 */
	public static final Set<BookingStatus> ACTIVE = Set
		.copyOf(EnumSet.of(HELD, PENDING_DRIVER_APPROVAL, CONFIRMED, BOARDED));

	/** Waits for a payment or the driver's answer, and expires without it. */
	public static final Set<BookingStatus> UNCONFIRMED = Set.copyOf(EnumSet.of(HELD, PENDING_DRIVER_APPROVAL));

	/** The passenger may still cancel, as long as the ride has not started ({@link Bookings#cancellable}). */
	public static final Set<BookingStatus> CANCELLABLE = Set
		.copyOf(EnumSet.of(HELD, PENDING_DRIVER_APPROVAL, CONFIRMED));

}
