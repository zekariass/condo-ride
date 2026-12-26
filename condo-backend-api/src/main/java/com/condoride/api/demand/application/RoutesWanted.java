package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.demand.infrastructure.SearchStore;

import org.springframework.stereotype.Service;

/** Who looked for a ride that a route could offer: for reports, which show only how many. */
@Service
public class RoutesWanted {

	/** Rides are published this long ahead, so somebody can have looked for a ride of today that long ago. */
	private static final Duration AHEAD = Duration.ofDays(14);

	private final SearchStore searches;

	private final DemandProperties properties;

	private final Clock clock;

	RoutesWanted(SearchStore searches, DemandProperties properties, Clock clock) {
		this.searches = searches;
		this.properties = properties;
		this.clock = clock;
	}

	/** Every search for a ride in the time; one that several routes could serve comes once for each of them. */
	public List<Search> between(Instant from, Instant until) {
		return searches.wantedFrom(from, until);
	}

	/** Searches for rides before this moment may have been deleted already. */
	public Instant completeSince() {
		return clock.instant().minus(properties.searchRetention()).plus(AHEAD);
	}

	/**
	 * @param from when the ride should leave at the earliest, and {@code to} at the latest
	 * @param found whether any ride suited, on this route or another
	 */
	public record Search(UUID routeId, UUID personId, Instant from, Instant to, boolean found) {
	}

}
