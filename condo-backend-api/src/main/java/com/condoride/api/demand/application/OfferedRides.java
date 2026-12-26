package com.condoride.api.demand.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.application.WalkableStops.Ends;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.ride.application.RideSearch.Section;

/**
 * What some rides offer at this moment, read once and then compared with any number of alerts: a ride on a popular way
 * can concern thousands.
 */
final class OfferedRides {

	private final Map<UUID, List<Offered>> byRide;

	/** Straight-line metres to the stops of these rides, by place id and then by stop. */
	private final Map<UUID, Map<UUID, Double>> stopsNear;

	private final WalkableStops walkable;

	OfferedRides(List<Offered> offered, WalkableStops walkable) {
		this.walkable = walkable;
		this.byRide = offered.stream().collect(Collectors.groupingBy(Offered::rideId));
		this.stopsNear = new HashMap<>();
		walkable
			.near(offered.stream()
				.map(Offered::section)
				.flatMap(section -> List.of(section.pickup().placeId(), section.dropoff().placeId()).stream())
				.collect(Collectors.toSet()))
			.forEach((stop, places) -> places.forEach(
					(place, metres) -> stopsNear.computeIfAbsent(place, id -> new HashMap<>()).put(stop, metres)));
	}

	Collection<Offered> all() {
		return byRide.values().stream().flatMap(List::stream).toList();
	}

	/** Every place within the longest walk of a stop where these rides collect. */
	Set<UUID> placesNearPickups() {
		return placesNear(section -> section.pickup().placeId());
	}

	Set<UUID> placesNearDropoffs() {
		return placesNear(section -> section.dropoff().placeId());
	}

	private Set<UUID> placesNear(Function<Section, UUID> stop) {
		Set<UUID> stops = all().stream().map(Offered::section).map(stop).collect(Collectors.toSet());
		return stopsNear.entrySet()
			.stream()
			.filter(place -> place.getValue().keySet().stream().anyMatch(stops::contains))
			.map(Map.Entry::getKey)
			.collect(Collectors.toSet());
	}

	/**
	 * The ride on the section that Browse would show for the alert: same stops within walking distance, same choice
	 * among them, seats, day and window. Empty when it would not show the ride.
	 */
	Optional<Match> fit(SavedRoute alert, UUID rideId) {
		Ends ends = walkable.of(stopsNear.get(alert.originPlaceId()), stopsNear.get(alert.destinationPlaceId()),
				alert.maxWalkMeters());
		List<Offered> fitting = byRide.getOrDefault(rideId, List.of())
			.stream()
			.filter(offered -> ends.origins().containsKey(offered.section().pickup().placeId()))
			.filter(offered -> ends.destinations().containsKey(offered.section().dropoff().placeId()))
			.filter(offered -> offered.section().seatsFree() >= alert.seats())
			.filter(offered -> alert.wants(offered.pickupAt()))
			.toList();
		return Optional.ofNullable(Match.best(fitting, ends, Map.of()).get(rideId));
	}

}
