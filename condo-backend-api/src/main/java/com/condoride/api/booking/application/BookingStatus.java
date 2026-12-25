package com.condoride.api.booking.application;

import java.util.EnumSet;
import java.util.Set;

/** Reservation and attendance of a booking (technical design §8.2). Payment has its own fields. */
public enum BookingStatus {

	HELD, PENDING_DRIVER_APPROVAL, CONFIRMED, BOARDED, COMPLETED, NO_SHOW, CANCELLED, EXPIRED, REJECTED;

	/** Holds seats: exactly these bookings have ACTIVE segment allocations. */
	public static final Set<BookingStatus> ACTIVE = Set
		.copyOf(EnumSet.of(HELD, PENDING_DRIVER_APPROVAL, CONFIRMED, BOARDED));

	/** The passenger may still cancel, as long as the ride has not started. */
	public static final Set<BookingStatus> CANCELLABLE = Set
		.copyOf(EnumSet.of(HELD, PENDING_DRIVER_APPROVAL, CONFIRMED));

}
