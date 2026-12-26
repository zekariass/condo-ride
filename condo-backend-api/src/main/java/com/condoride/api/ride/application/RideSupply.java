package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.ride.infrastructure.RideSupplyStore;

import org.springframework.stereotype.Service;

/** What drivers offer, counted in trips and seats: for demand analysis, not for booking. */
@Service
public class RideSupply {

	private final RideSupplyStore store;

	RideSupply(RideSupplyStore store) {
		this.store = store;
	}

	/** Trips on these route versions that depart between the two, both included, and were not called off. */
	public List<Trip> departing(Collection<UUID> routeVersionIds, Instant from, Instant to) {
		return routeVersionIds.isEmpty() ? List.of() : store.departing(routeVersionIds, from, to);
	}

	/** When this driver is on the road or will be, at any moment between the two. */
	public List<Span> of(UUID driverId, Instant from, Instant to) {
		return store.of(driverId, from, to);
	}

	/** The route versions that this driver has published a trip on since then. */
	public Set<UUID> versionsDriven(UUID driverId, Instant since) {
		return store.versionsDriven(driverId, since);
	}

	/** @param seatsFree on its fullest section */
	public record Trip(UUID rideId, UUID routeVersionId, Instant departureAt, int seatsTotal, int seatsFree) {
	}

	/** Planned times. */
	public record Span(Instant departureAt, Instant arrivalAt) {

		public boolean overlaps(Instant from, Instant to) {
			return departureAt.isBefore(to) && arrivalAt.isAfter(from);
		}

	}

}
