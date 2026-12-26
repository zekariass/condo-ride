package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.ride.infrastructure.RideSearchStore;

import org.springframework.stereotype.Service;

/** How often drivers leave on time, for ranking (technical design §9.5): their completed rides of the last 90 days. */
@Service
public class Punctuality {

	static final Duration PERIOD = Duration.ofDays(90);

	/** A ride that started this long after its planned departure was still on time. */
	static final Duration TOLERANCE = Duration.ofMinutes(5);

	private final RideSearchStore rides;

	private final Clock clock;

	Punctuality(RideSearchStore rides, Clock clock) {
		this.rides = rides;
		this.clock = clock;
	}

	/** By driver id, with one query; drivers without completed rides are left out. */
	public Map<UUID, Tally> of(Collection<UUID> driverIds) {
		return driverIds.isEmpty() ? Map.of()
				: rides.punctuality(driverIds, clock.instant().minus(PERIOD), TOLERANCE);
	}

	/** @param onTime of the {@code completed} rides */
	public record Tally(int completed, int onTime) {

		public static final Tally NONE = new Tally(0, 0);

	}

}
