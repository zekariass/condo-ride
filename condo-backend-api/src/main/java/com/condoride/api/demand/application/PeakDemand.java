package com.condoride.api.demand.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.booking.application.RideBookings.Journey;
import com.condoride.api.demand.application.WalkableStops.Ends;
import com.condoride.api.demand.infrastructure.SearchStore;
import com.condoride.api.geo.application.PeakHours;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.geo.application.RouteCatalog.Window;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.passenger.application.SavedRoutes;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.RideSupply;
import com.condoride.api.ride.application.RideSupply.Trip;

import org.springframework.stereotype.Component;

/**
 * Who still needs a ride in the peak hours of each route, and what drivers offer then (technical design §9.7). Somebody
 * who looked for a ride or has a route alert counts once for each route and peak window, with the most seats they
 * asked for, until they have a booking at that time. Several routes can serve the same way: then each of them counts.
 *
 * <p>A search or an alert belongs to the first peak window it touches, so that "any time today" is not counted twice.
 */
@Component
class PeakDemand {

	private static final int PAGE = 1000;

	private final RouteCatalog routes;

	private final PeakHours peakHours;

	private final SearchStore searches;

	private final SavedRoutes savedRoutes;

	private final WalkableStops walkable;

	private final RideBookings bookings;

	private final RideSupply supply;

	PeakDemand(RouteCatalog routes, PeakHours peakHours, SearchStore searches, SavedRoutes savedRoutes,
			WalkableStops walkable, RideBookings bookings, RideSupply supply) {
		this.routes = routes;
		this.peakHours = peakHours;
		this.searches = searches;
		this.savedRoutes = savedRoutes;
		this.walkable = walkable;
		this.bookings = bookings;
		this.supply = supply;
	}

	/** Every peak window of every ACTIVE route on these days, both included: by route code, then by time. */
	List<Peak> between(LocalDate first, LocalDate last) {
		List<RouteVersion> active = routes.active();
		Map<UUID, List<Window>> hours = peakHours.of(active.stream().map(route -> route.route().id()).toList());
		List<LocalDate> days = first.datesUntil(last.plusDays(1)).toList();
		List<Slot> slots = active.stream()
			.map(route -> route.route().id())
			.flatMap(id -> days.stream().flatMap(day -> on(day, id, hours.get(id))))
			.toList();
		if (slots.isEmpty()) {
			return List.of();
		}
		Instant from = slots.stream().map(Slot::from).min(Instant::compareTo).orElseThrow();
		Instant to = slots.stream().map(Slot::to).max(Instant::compareTo).orElseThrow();

		Map<Slot, Map<UUID, Integer>> wanted = new HashMap<>();
		slots.forEach(slot -> wanted.put(slot, new HashMap<>()));
		searches.wantedBetween(from, to)
			.forEach(search -> firstPeak(search.routeId(), hours.get(search.routeId()), search.from(), search.to())
				.map(wanted::get)
				.ifPresent(people -> people.merge(search.passengerId(), search.seats(), Math::max)));
		addAlerts(wanted, active, hours, days);
		leaveOutBooked(wanted, from, to);

		Map<UUID, List<Trip>> trips = trips(active, from, to);
		Map<UUID, RouteVersion> byId = active.stream().collect(Collectors.toMap(route -> route.route().id(), route -> route));
		return slots.stream()
			.map(slot -> new Peak(byId.get(slot.routeId()), slot.day(), slot.from(), slot.to(), Map.copyOf(wanted.get(slot)),
					trips.getOrDefault(slot.routeId(), List.of())
						.stream()
						.filter(trip -> !trip.departureAt().isBefore(slot.from()) && !trip.departureAt().isAfter(slot.to()))
						.toList()))
			.toList();
	}

	private void addAlerts(Map<Slot, Map<UUID, Integer>> wanted, List<RouteVersion> active,
			Map<UUID, List<Window>> hours, List<LocalDate> days) {
		List<SavedRoute> page = List.of();
		do {
			page = savedRoutes.allAlerts(page.isEmpty() ? null : page.getLast().id(), PAGE);
			ServedWays ways = new ServedWays(page, active, walkable);
			for (SavedRoute alert : page) {
				List<RouteVersion> serving = ways.of(alert);
				days.stream()
					.filter(alert::on)
					.forEach(day -> serving.forEach(route -> firstPeak(route.route().id(), hours.get(route.route().id()),
							alert.start(day), alert.end(day))
						.map(wanted::get)
						.ifPresent(people -> people.merge(alert.userId(), alert.seats(), Math::max))));
			}
		}
		while (page.size() == PAGE);
	}

	private void leaveOutBooked(Map<Slot, Map<UUID, Integer>> wanted, Instant from, Instant to) {
		Set<UUID> people = wanted.values().stream().flatMap(slot -> slot.keySet().stream()).collect(Collectors.toSet());
		Map<UUID, List<Journey>> journeys = bookings.journeysMade(people, from, to);
		wanted.forEach((slot, waiting) -> waiting.keySet()
			.removeIf(person -> journeys.getOrDefault(person, List.of())
				.stream()
				.anyMatch(journey -> journey.overlaps(slot.from(), slot.to()))));
	}

	/** By route id. */
	private Map<UUID, List<Trip>> trips(List<RouteVersion> active, Instant from, Instant to) {
		// Rides keep the version they were published on, also when the route has a newer one.
		Map<UUID, UUID> versions = routes.versionsOf(active.stream().map(route -> route.route().id()).toList());
		return supply.departing(versions.keySet(), from, to)
			.stream()
			.collect(Collectors.groupingBy(trip -> versions.get(trip.routeVersionId())));
	}

	private static Stream<Slot> on(LocalDate day, UUID routeId, List<Window> hours) {
		return hours.stream()
			.filter(window -> window.day() == day.getDayOfWeek())
			.map(window -> new Slot(routeId, day, at(day, window.start()), at(day, window.end())));
	}

	/** Empty when no peak window, or none of a route that is not ACTIVE any more, touches the time. */
	private static Optional<Slot> firstPeak(UUID routeId, List<Window> hours, Instant from, Instant to) {
		return hours == null || hours.isEmpty() ? Optional.empty()
				: day(from).datesUntil(day(to).plusDays(1))
					.flatMap(day -> on(day, routeId, hours))
					.filter(slot -> slot.to().isAfter(from) && slot.from().isBefore(to))
					.findFirst();
	}

	private static LocalDate day(Instant at) {
		return LocalDate.ofInstant(at, TimeConfig.ADDIS_ABABA);
	}

	private static Instant at(LocalDate day, LocalTime time) {
		return day.atTime(time).atZone(TimeConfig.ADDIS_ABABA).toInstant();
	}

	private record Slot(UUID routeId, LocalDate day, Instant from, Instant to) {
	}

	/**
	 * One peak window of a route on one day.
	 *
	 * @param waiting the seats wanted, by the person who has no booking at that time
	 * @param trips departing in the window, the full ones too
	 */
	record Peak(RouteVersion route, LocalDate day, Instant from, Instant to, Map<UUID, Integer> waiting,
			List<Trip> trips) {

		int seatsWanted() {
			return waiting.values().stream().mapToInt(Integer::intValue).sum();
		}

		int seatsOffered() {
			return trips.stream().mapToInt(Trip::seatsTotal).sum();
		}

		int seatsFree() {
			return trips.stream().mapToInt(Trip::seatsFree).sum();
		}

		int seatsShort() {
			return Math.max(0, seatsWanted() - seatsFree());
		}

		/** Without this person's own wish. */
		Peak without(UUID personId) {
			return !waiting.containsKey(personId) ? this
					: new Peak(route, day, from, to,
							waiting.entrySet()
								.stream()
								.filter(entry -> !entry.getKey().equals(personId))
								.collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
							trips);
		}

	}

	/** Which routes go the way of an alert, within its walk: compared in memory, with one query for all the places. */
	static final class ServedWays {

		private final List<RouteVersion> active;

		private final WalkableStops walkable;

		private final Map<UUID, Map<UUID, Double>> near;

		private final Map<Way, List<RouteVersion>> known = new HashMap<>();

		ServedWays(Collection<SavedRoute> alerts, List<RouteVersion> active, WalkableStops walkable) {
			this(active, walkable,
					alerts.stream()
						.flatMap(alert -> Stream.of(alert.originPlaceId(), alert.destinationPlaceId()))
						.collect(Collectors.toSet()));
		}

		ServedWays(List<RouteVersion> active, WalkableStops walkable, Set<UUID> placeIds) {
			this.active = active;
			this.walkable = walkable;
			this.near = placeIds.isEmpty() ? Map.of() : walkable.near(placeIds);
		}

		List<RouteVersion> of(SavedRoute alert) {
			return of(alert.originPlaceId(), alert.destinationPlaceId(), alert.maxWalkMeters());
		}

		List<RouteVersion> of(UUID originPlaceId, UUID destinationPlaceId, int maxWalkMeters) {
			return known.computeIfAbsent(new Way(originPlaceId, destinationPlaceId, maxWalkMeters), way -> {
				Ends ends = ends(originPlaceId, destinationPlaceId, maxWalkMeters);
				return active.stream().filter(route -> serves(route, ends)).toList();
			});
		}

		Ends ends(UUID originPlaceId, UUID destinationPlaceId, int maxWalkMeters) {
			return walkable.of(near.get(originPlaceId), near.get(destinationPlaceId), maxWalkMeters);
		}

		/** As {@link RouteCatalog#between}. */
		private static boolean serves(RouteVersion route, Ends ends) {
			boolean collected = false;
			for (Stop stop : route.stops()) {
				if (collected && stop.dropoffAllowed() && ends.destinations().containsKey(stop.placeId())) {
					return true;
				}
				collected |= stop.pickupAllowed() && ends.origins().containsKey(stop.placeId());
			}
			return false;
		}

		private record Way(UUID originPlaceId, UUID destinationPlaceId, int maxWalkMeters) {
		}

	}

}
