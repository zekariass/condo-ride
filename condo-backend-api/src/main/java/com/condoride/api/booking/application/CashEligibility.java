package com.condoride.api.booking.application;

import java.util.UUID;

/**
 * Whether a driver may take new cash bookings (product requirements §16.8). Settlement implements it once commission
 * on cash rides exists (M4), without booking depending on that module. Called inside the booking transaction, with the
 * ride locked.
 */
public interface CashEligibility {

	boolean mayTakeCash(UUID driverId);

}
