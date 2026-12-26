package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.demand.application.RideMatcher.Ask;
import com.condoride.api.demand.application.SavedRouteViews.NextRides;
import com.condoride.api.demand.application.SavedRouteViews.SavedRouteEnd;
import com.condoride.api.demand.application.SavedRouteViews.SavedRouteView;
import com.condoride.api.demand.application.SearchCommands.Semantics;
import com.condoride.api.demand.application.SearchCommands.Window;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.passenger.application.SavedRouteCommands.NewSavedRoute;
import com.condoride.api.passenger.application.SavedRouteCommands.SavedRoutePatch;
import com.condoride.api.passenger.application.SavedRoutes;

import org.springframework.stereotype.Service;

/**
 * Saved routes together with the rides they would find now. They belong to the passenger module, which must not know
 * the search engine; that is why their endpoints are here.
 */
@Service
public class SavedRouteDesk {

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private final SavedRoutes savedRoutes;

	private final RideMatcher matcher;

	private final WalkableStops walkable;

	private final PlaceCatalog places;

	private final DemandProperties properties;

	private final Clock clock;

	SavedRouteDesk(SavedRoutes savedRoutes, RideMatcher matcher, WalkableStops walkable, PlaceCatalog places,
			DemandProperties properties, Clock clock) {
		this.savedRoutes = savedRoutes;
		this.matcher = matcher;
		this.walkable = walkable;
		this.places = places;
		this.properties = properties;
		this.clock = clock;
	}

	/** Oldest first. */
	public List<SavedRouteView> list(UUID userId) {
		List<SavedRoute> routes = savedRoutes.list(userId);
		return views(routes, nextRides(userId, routes));
	}

	public SavedRouteView get(UUID userId, UUID id) {
		List<SavedRoute> route = List.of(savedRoutes.get(userId, id));
		return views(route, nextRides(userId, route)).getFirst();
	}

	public SavedRouteView create(UUID userId, NewSavedRoute request) {
		return views(List.of(savedRoutes.create(userId, request, properties.defaultWalkMeters())), Map.of()).getFirst();
	}

	/** @param versionMatches from {@code If-Match}; {@code null}: no precondition */
	public SavedRouteView update(UUID userId, UUID id, IntPredicate versionMatches, SavedRoutePatch patch) {
		return views(List.of(savedRoutes.update(userId, id, versionMatches, patch)), Map.of()).getFirst();
	}

	public void delete(UUID userId, UUID id) {
		savedRoutes.delete(userId, id);
	}

	/** What Browse would find for each alert on its next day, counted together. */
	private Map<UUID, NextRides> nextRides(UUID userId, List<SavedRoute> routes) {
		List<SavedRoute> alerts = routes.stream().filter(SavedRoute::alertsEnabled).toList();
		if (alerts.isEmpty()) {
			return Map.of();
		}
		Instant now = clock.instant();
		Map<UUID, Map<UUID, Double>> near = walkable.near(ends(alerts));
		List<LocalDate> days = alerts.stream().map(alert -> alert.nextDay(now)).toList();
		List<Ask> asks = Stream.iterate(0, i -> i < alerts.size(), i -> i + 1).map(i -> {
			SavedRoute alert = alerts.get(i);
			return new Ask(
					walkable.of(near.get(alert.originPlaceId()), near.get(alert.destinationPlaceId()),
							alert.maxWalkMeters()),
					new Window(alert.start(days.get(i)), alert.end(days.get(i)), Semantics.LEAVE_AFTER), alert.seats(),
					null, false, null, null, null, null, properties.maxSections());
		}).toList();
		List<Integer> counts = matcher.counts(userId, asks);
		Map<UUID, NextRides> next = new HashMap<>();
		for (int i = 0; i < alerts.size(); i++) {
			next.put(alerts.get(i).id(), new NextRides(counts.get(i), days.get(i)));
		}
		return next;
	}

	private List<SavedRouteView> views(List<SavedRoute> routes, Map<UUID, NextRides> nextRides) {
		Map<UUID, StopPlace> names = places.findAll(ends(routes));
		return routes.stream()
			.map(route -> new SavedRouteView(route.id(), end(names.get(route.originPlaceId())),
					end(names.get(route.destinationPlaceId())), route.daysOfWeek(), route.windowStart().format(HH_MM),
					route.windowEnd().format(HH_MM), route.seats(), route.maxWalkMeters(), route.alertsEnabled(),
					nextRides.get(route.id()), route.createdAt(), route.version()))
			.toList();
	}

	private static List<UUID> ends(List<SavedRoute> routes) {
		return List.copyOf(routes.stream()
			.flatMap(route -> Stream.of(route.originPlaceId(), route.destinationPlaceId()))
			.collect(Collectors.toSet()));
	}

	private static SavedRouteEnd end(StopPlace place) {
		return new SavedRouteEnd(place.id(), place.nameEn(), place.nameAm());
	}

}
