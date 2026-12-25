package com.condoride.api.booking.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * What passengers gave their drivers. The safety module, which owns ratings, implements it, so that booking does not
 * depend on that module: it needs {@link CompletedTrips} to know what may be rated.
 */
public interface GivenRatings {

	/** Stars by booking id; bookings that were not rated are left out. */
	Map<UUID, Integer> stars(Collection<UUID> bookingIds);

}
