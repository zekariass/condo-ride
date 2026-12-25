package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.ride.infrastructure.RideStore;

import org.springframework.stereotype.Service;

/** Rides that were completed, for checks over all of them. */
@Service
public class CompletedRides {

	private final RideStore rides;

	CompletedRides(RideStore rides) {
		this.rides = rides;
	}

	/**
	 * In the order of the ids, which are ids of rides in COMPLETED only.
	 *
	 * @param since of the completion, included
	 * @param after the last id of the previous page, or {@code null}
	 */
	public List<UUID> since(Instant since, UUID after, int limit) {
		return rides.completedSince(since, after, limit);
	}

}
