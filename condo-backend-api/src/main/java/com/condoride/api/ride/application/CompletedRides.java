package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.ride.infrastructure.RideStore;

import org.springframework.stereotype.Service;

/** Rides that were completed. */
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

	/** Empty for a ride that is not completed. */
	public Optional<Run> run(UUID rideId) {
		return rides.find(rideId)
			.filter(ride -> RideStatus.COMPLETED.name().equals(ride.getStatus()))
			.map(ride -> new Run(ride.getCompletedAt(),
					!ride.getStartedAt().isAfter(ride.getDepartureAt().plus(Punctuality.TOLERANCE))));
	}

	/** @param onTime it left on time, as for the ranking */
	public record Run(Instant completedAt, boolean onTime) {
	}

}
