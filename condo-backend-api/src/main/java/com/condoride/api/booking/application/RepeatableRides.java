package com.condoride.api.booking.application;

import java.util.Collection;
import java.util.Set;
import java.util.UUID;

/** Which rides a passenger could repeat (API specification §3.14), for whoever shows them. */
public interface RepeatableRides {

	/**
	 * Of these rides, the ones of an active schedule of another driver that this passenger does not repeat yet, and
	 * that takes cash: repeating bookings cannot be paid online yet. What became of the ride itself does not matter.
	 */
	Set<UUID> repeatable(UUID passengerId, Collection<UUID> rideIds);

}
