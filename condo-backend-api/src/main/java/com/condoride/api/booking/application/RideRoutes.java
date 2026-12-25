package com.condoride.api.booking.application;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;

import org.springframework.stereotype.Service;

/** Which route a ride was on, for lists of rides in other modules. */
@Service
public class RideRoutes {

	private final Rides rides;

	private final RouteCatalog routes;

	RideRoutes(Rides rides, RouteCatalog routes) {
		this.rides = rides;
		this.routes = routes;
	}

	/** By ride id, with the same few queries however many there are; unknown ids are left out. */
	public Map<UUID, RouteName> of(Collection<UUID> rideIds) {
		if (rideIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Ride> found = rides.findAll(rideIds);
		Map<UUID, RouteVersion> versions = routes
			.findAll(found.values().stream().map(Ride::routeVersionId).collect(Collectors.toSet()));
		Map<UUID, RouteName> names = new HashMap<>();
		found.forEach((id, ride) -> {
			Route route = versions.get(ride.routeVersionId()).route();
			names.put(id, new RouteName(route.code(), route.nameEn(), route.nameAm()));
		});
		return names;
	}

	public record RouteName(String code, String nameEn, String nameAm) {
	}

}
