package com.condoride.api.demand.application;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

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
		Map<UUID, Integer> walks = new HashMap<>();
		places.within(centre, maxWalkMeters / properties.walkDetourFactor())
			.forEach((id, metres) -> walks.put(id, (int) Math.round(metres * properties.walkDetourFactor())));
		if (spot.placeId() != null) {
			walks.put(spot.placeId(), 0);
		}
		return walks;
	}

	/** Approximate walking metres by place id. */
	record Ends(Map<UUID, Integer> origins, Map<UUID, Integer> destinations) {
	}

}
