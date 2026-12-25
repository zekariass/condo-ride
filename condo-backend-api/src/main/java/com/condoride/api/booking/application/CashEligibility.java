package com.condoride.api.booking.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/**
 * Whether a driver may take new cash bookings (product requirements §16.8). Settlement implements it, without booking
 * depending on that module.
 */
public interface CashEligibility {

	/** Called inside the booking transaction, with the ride locked. Holds the driver's cash position until it ends. */
	boolean mayTakeCash(UUID driverId);

	/** Without locks, for what passengers are shown. @return those of the drivers who may not take cash now */
	Set<UUID> restricted(Collection<UUID> driverIds);

}
