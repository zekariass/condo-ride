package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.demand.application.DemandViews.PeakReport;
import com.condoride.api.demand.application.DemandViews.PeakRow;
import com.condoride.api.demand.application.DemandViews.UnmetDemand;
import com.condoride.api.demand.application.DemandViews.UnmetWay;
import com.condoride.api.demand.application.DemandViews.UnservedWay;
import com.condoride.api.demand.application.DemandViews.WayEnd;
import com.condoride.api.demand.application.DiscoveryViews.ResultRoute;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.application.PeakDemand.Peak;
import com.condoride.api.demand.application.PeakDemand.ServedWays;
import com.condoride.api.demand.application.RideMatcher.Ask;
import com.condoride.api.demand.application.SearchCommands.Semantics;
import com.condoride.api.demand.application.SearchCommands.Window;
import com.condoride.api.demand.application.WalkableStops.Ends;
import com.condoride.api.demand.infrastructure.SearchStore;
import com.condoride.api.demand.infrastructure.SearchStore.Unserved;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.passenger.application.SavedRoutes;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;

/** Demand for operations (product requirements §10.8, §22): where and when another driver or route would help. */
@Service
public class DemandReports {

	/** Searches are kept for 90 days; rides are generated for 14. */
	private static final int DAYS_BACK = 30;

	private static final int DAYS_AHEAD = 14;

	private static final Duration ALERTS_AHEAD = Duration.ofDays(7);

	private static final Duration SEARCHED_SINCE = Duration.ofDays(30);

	/** Every way takes two queries to look for its rides. */
	private static final int MOST_WAYS = 100;

	private static final int PAGE = 1000;

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private final PeakDemand demand;

	private final SavedRoutes savedRoutes;

	private final SearchStore searches;

	private final RouteCatalog routes;

	private final PlaceCatalog places;

	private final WalkableStops walkable;

	private final RideMatcher matcher;

	private final DemandProperties properties;

	private final Clock clock;

	DemandReports(PeakDemand demand, SavedRoutes savedRoutes, SearchStore searches, RouteCatalog routes,
			PlaceCatalog places, WalkableStops walkable, RideMatcher matcher, DemandProperties properties, Clock clock) {
		this.demand = demand;
		this.savedRoutes = savedRoutes;
		this.searches = searches;
		this.routes = routes;
		this.places = places;
		this.walkable = walkable;
		this.matcher = matcher;
		this.properties = properties;
		this.clock = clock;
	}

	/** @param date in Addis Ababa; {@code null} for today */
	public PeakReport peak(LocalDate date) {
		LocalDate today = LocalDate.ofInstant(clock.instant(), TimeConfig.ADDIS_ABABA);
		LocalDate day = date == null ? today : date;
		if (day.isBefore(today.minusDays(DAYS_BACK)) || day.isAfter(today.plusDays(DAYS_AHEAD))) {
			throw FieldErrors.of("date",
					"must be at most " + DAYS_BACK + " days ago and " + DAYS_AHEAD + " days ahead");
		}
		List<Peak> peaks = demand.between(day, day);
		int people = (int) peaks.stream().flatMap(peak -> peak.waiting().keySet().stream()).distinct().count();
		List<PeakRow> rows = peaks.stream()
			.map(peak -> new PeakRow(ResultRoute.of(peak.route().route()), peak.from(), peak.to(), peak.waiting().size(),
					peak.seatsWanted(), peak.trips().size(), peak.seatsOffered(), peak.seatsFree(), peak.seatsShort()))
			.sorted(Comparator.comparingInt(PeakRow::seatsShort)
				.thenComparingInt(PeakRow::peopleWaiting)
				.reversed()
				.thenComparing(PeakRow::start)
				.thenComparing(row -> row.route().code()))
			.toList();
		return new PeakReport(day, people, sum(rows, PeakRow::seatsOffered),
				sum(rows, PeakRow::seatsFree), sum(rows, PeakRow::trips),
				(int) rows.stream().filter(row -> row.seatsShort() > 0).count(), rows);
	}

	public UnmetDemand unmet() {
		List<RouteVersion> active = routes.active();
		List<UnmetAlerts> alerts = unmetAlerts();
		List<Unserved> unserved = searches.withoutRoute(clock.instant().minus(SEARCHED_SINCE), MOST_WAYS);
		Set<UUID> placeIds = Stream
			.concat(alerts.stream().flatMap(way -> Stream.of(way.originPlaceId(), way.destinationPlaceId())),
					unserved.stream().flatMap(way -> Stream.of(way.originPlaceId(), way.destinationPlaceId())))
			.collect(Collectors.toSet());
		Map<UUID, StopPlace> names = places.findAll(placeIds);
		ServedWays served = new ServedWays(active, walkable, placeIds);
		return new UnmetDemand(alerts.stream().map(way -> view(way, names, served)).toList(), unserved.stream()
			// A route may have been opened since.
			.filter(way -> served.of(way.originPlaceId(), way.destinationPlaceId(), properties.defaultWalkMeters())
				.isEmpty())
			.map(way -> new UnservedWay(end(names, way.originPlaceId()), end(names, way.destinationPlaceId()),
					way.people(), way.lastSearchedAt()))
			.toList());
	}

	/** Of the ways that most people have alerts for, those alerts that no ride suits. */
	private List<UnmetAlerts> unmetAlerts() {
		Map<List<UUID>, List<SavedRoute>> byWay = new LinkedHashMap<>();
		List<SavedRoute> page = List.of();
		do {
			page = savedRoutes.allAlerts(page.isEmpty() ? null : page.getLast().id(), PAGE);
			page.forEach(alert -> byWay
				.computeIfAbsent(List.of(alert.originPlaceId(), alert.destinationPlaceId()), way -> new ArrayList<>())
				.add(alert));
		}
		while (page.size() == PAGE);
		List<UnmetAlerts> ways = byWay.values()
			.stream()
			.map(UnmetAlerts::new)
			.sorted(Comparator.comparingInt(UnmetAlerts::people).reversed())
			.limit(MOST_WAYS)
			.toList();
		if (ways.isEmpty()) {
			return List.of();
		}
		ServedWays near = new ServedWays(ways.stream().flatMap(way -> way.alerts().stream()).toList(), List.of(), walkable);
		List<Ends> ends = ways.stream()
			.map(way -> near.ends(way.originPlaceId(), way.destinationPlaceId(),
					way.alerts().stream().mapToInt(SavedRoute::maxWalkMeters).max().orElseThrow()))
			.toList();
		Instant now = clock.instant();
		Window window = new Window(now, now.plus(ALERTS_AHEAD), Semantics.LEAVE_AFTER);
		List<List<Offered>> offers = matcher.offers(ends.stream()
			.map(way -> new Ask(way, window, 1, null, false, null, null, null, null, Integer.MAX_VALUE))
			.toList());
		List<UnmetAlerts> unmet = new ArrayList<>();
		for (int i = 0; i < ways.size(); i++) {
			Ends way = ends.get(i);
			List<Offered> offered = offers.get(i);
			List<SavedRoute> left = ways.get(i)
				.alerts()
				.stream()
				.filter(alert -> offered.stream().noneMatch(ride -> suits(ride, alert, way)))
				.toList();
			if (!left.isEmpty()) {
				unmet.add(new UnmetAlerts(left));
			}
		}
		unmet.sort(Comparator.comparingInt(UnmetAlerts::people).reversed());
		return unmet;
	}

	private static boolean suits(Offered ride, SavedRoute alert, Ends ends) {
		return ride.section().seatsFree() >= alert.seats() && alert.wants(ride.pickupAt())
				&& ends.origins().get(ride.section().pickup().placeId()) <= alert.maxWalkMeters()
				&& ends.destinations().get(ride.section().dropoff().placeId()) <= alert.maxWalkMeters();
	}

	private static UnmetWay view(UnmetAlerts way, Map<UUID, StopPlace> names, ServedWays served) {
		List<SavedRoute> alerts = way.alerts();
		return new UnmetWay(end(names, way.originPlaceId()), end(names, way.destinationPlaceId()), way.people(),
				alerts.stream()
					.collect(Collectors.toMap(SavedRoute::userId, SavedRoute::seats, Math::max))
					.values()
					.stream()
					.mapToInt(Integer::intValue)
					.sum(),
				alerts.stream().mapToInt(SavedRoute::daysOfWeek).reduce(0, (a, b) -> a | b),
				time(alerts, SavedRoute::windowStart, Comparator.naturalOrder()),
				time(alerts, SavedRoute::windowEnd, Comparator.reverseOrder()),
				alerts.stream()
					.flatMap(alert -> served.of(alert).stream())
					.map(RouteVersion::route)
					.distinct()
					.map(ResultRoute::of)
					.toList());
	}

	private static String time(Collection<SavedRoute> alerts, Function<SavedRoute, LocalTime> of,
			Comparator<LocalTime> first) {
		return alerts.stream().map(of).min(first).orElseThrow().format(HH_MM);
	}

	private static WayEnd end(Map<UUID, StopPlace> names, UUID placeId) {
		StopPlace place = names.get(placeId);
		return new WayEnd(placeId, place.nameEn(), place.nameAm());
	}

	private static int sum(List<PeakRow> rows, Function<PeakRow, Integer> of) {
		return rows.stream().mapToInt(of::apply).sum();
	}

	/** Alerts for one way: from the same place to the same other one. */
	private record UnmetAlerts(List<SavedRoute> alerts) {

		UUID originPlaceId() {
			return alerts.getFirst().originPlaceId();
		}

		UUID destinationPlaceId() {
			return alerts.getFirst().destinationPlaceId();
		}

		int people() {
			return (int) alerts.stream().map(SavedRoute::userId).distinct().count();
		}

	}

}
