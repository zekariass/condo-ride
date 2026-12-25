package com.condoride.api.booking.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;

/** When a vehicle on its way reaches a passenger's pickup and drop-off (technical design §8.3). */
record Approach(Instant pickupAt, Instant dropoffAt) {

	/** Empty when that cannot be told, because the position is missing or old, or when the vehicle is there or gone. */
	static Optional<Approach> of(Progress progress, int pickupSeq, int dropoffSeq) {
		if (progress == null || progress.position() == null || progress.position().stale()) {
			return Optional.empty();
		}
		StopProgress pickup = stop(progress, pickupSeq).orElse(null);
		StopProgress dropoff = stop(progress, dropoffSeq).orElse(null);
		if (pickup == null || dropoff == null || pickup.passed() || pickup.eta() == null || dropoff.eta() == null) {
			return Optional.empty();
		}
		// Microseconds, as stored.
		Instant pickupAt = pickup.eta().truncatedTo(ChronoUnit.MICROS);
		Instant dropoffAt = dropoff.eta().truncatedTo(ChronoUnit.MICROS);
		return Optional.of(new Approach(pickupAt, dropoffAt.isBefore(pickupAt) ? pickupAt : dropoffAt));
	}

	static Optional<StopProgress> stop(Progress progress, int seq) {
		return progress.stops().stream().filter(stop -> stop.seq() == seq).findFirst();
	}

	/** Stops the vehicle still has to reach, this one included. */
	static int stopsAway(Progress progress, int seq) {
		return (int) progress.stops()
			.stream()
			.filter(stop -> stop.seq() <= seq && !stop.passed() && stop.arrivedAt() == null)
			.count();
	}

	/** The best known time at a stop that is not passed: arrived, estimated, or else what was {@code planned}. */
	static Instant at(StopProgress stop, Instant planned) {
		Instant known = stop.arrivedAt() != null ? stop.arrivedAt() : stop.eta();
		return known == null ? planned : known.truncatedTo(ChronoUnit.MICROS);
	}

}
