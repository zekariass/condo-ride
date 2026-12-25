package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.ride.application.RideViews.RideStop;

/**
 * A journey that passed the publish rules: one vehicle on one route version at one time.
 *
 * @param locations where the driver collects and drops off, in route order
 * @param routeDefault the driver chose no locations, so these are the route's own
 */
record JourneyPlan(VehicleView vehicle, RouteVersion route, Instant departureAt, int seats, List<Location> locations,
		boolean routeDefault) {

	record Location(Stop stop, boolean pickup, boolean dropoff, boolean initialCollection) {
	}

	Instant timeAt(Stop stop) {
		return departureAt.plusSeconds(stop.typicalOffsetS());
	}

	Instant arrivalAt() {
		return timeAt(route.stops().getLast());
	}

	List<RideStop> stops() {
		Map<UUID, Location> byPlace = locations.stream()
			.collect(Collectors.toMap(location -> location.stop().placeId(), Function.identity()));
		return route.stops().stream().map(stop -> {
			Location location = byPlace.get(stop.placeId());
			return new RideStop(stop.seq(), stop.placeId(), stop.nameEn(), stop.nameAm(), timeAt(stop), timeAt(stop),
					location != null && location.pickup(), location != null && location.dropoff(), null,
					null);
		}).toList();
	}

}
