package com.condoride.api.demand.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.demand.application.SearchCommands.Criteria;
import com.condoride.api.demand.application.SearchCommands.Spot;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Component;

/** Turns the wanted origin and destination into stops within walking distance (technical design §9.2). */
@Component
class WalkableStops {

	private final PlaceCatalog places;

	private final DemandProperties properties;

	WalkableStops(PlaceCatalog places, DemandProperties properties) {
		this.places = places;
		this.properties = properties;
	}

	Ends of(Criteria criteria, int maxWalkMeters) {
		Map<UUID, Integer> origins = around(criteria.origin(), "criteria.origin.placeId", maxWalkMeters);
		Map<UUID, Integer> destinations = around(criteria.destination(), "criteria.destination.placeId", maxWalkMeters);
		return ends(origins, destinations);
	}

	/**
	 * The same for two places, from what {@link #near} told about them.
	 *
	 * @param nearOrigin straight-line metres by stop; {@code null} when the place is not ACTIVE: then nothing is found
	 */
	Ends of(Map<UUID, Double> nearOrigin, Map<UUID, Double> nearDestination, int maxWalkMeters) {
		return nearOrigin == null || nearDestination == null ? new Ends(Map.of(), Map.of())
				: ends(walks(within(nearOrigin, maxWalkMeters)), walks(within(nearDestination, maxWalkMeters)));
	}

	/** Straight-line metres between these ACTIVE places and everything within the longest walk of each. */
	Map<UUID, Map<UUID, Double>> near(Collection<UUID> placeIds) {
		return places.near(placeIds, radius(SearchCommands.MAX_WALK));
	}

	private static Ends ends(Map<UUID, Integer> origins, Map<UUID, Integer> destinations) {
		// A stop near both ends serves only the nearer one. Otherwise two such stops could match a ride that goes the
		// opposite way.
		Map<UUID, Integer> all = Map.copyOf(origins);
		origins.entrySet()
			.removeIf(stop -> destinations.containsKey(stop.getKey()) && destinations.get(stop.getKey()) < stop.getValue());
		destinations.entrySet()
			.removeIf(stop -> all.containsKey(stop.getKey()) && all.get(stop.getKey()) <= stop.getValue());
		return new Ends(origins, destinations);
	}

	private Map<UUID, Integer> around(Spot spot, String field, int maxWalkMeters) {
		LatLng centre = spot.point() != null ? spot.point()
				: places.locate(spot.placeId()).orElseThrow(() -> FieldErrors.of(field, "unknown place"));
		Map<UUID, Integer> walks = walks(places.within(centre, radius(maxWalkMeters)));
		if (spot.placeId() != null) {
			walks.put(spot.placeId(), 0);
		}
		return walks;
	}

	private Map<UUID, Double> within(Map<UUID, Double> near, int maxWalkMeters) {
		return near.entrySet()
			.stream()
			.filter(stop -> stop.getValue() <= radius(maxWalkMeters))
			.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
	}

	private Map<UUID, Integer> walks(Map<UUID, Double> near) {
		Map<UUID, Integer> walks = new HashMap<>();
		near.forEach((id, metres) -> walks.put(id, (int) Math.round(metres * properties.walkDetourFactor())));
		return walks;
	}

	/** In a straight line. */
	private double radius(int maxWalkMeters) {
		return maxWalkMeters / properties.walkDetourFactor();
	}

	/** Approximate walking metres by place id. */
	record Ends(Map<UUID, Integer> origins, Map<UUID, Integer> destinations) {
	}

}
