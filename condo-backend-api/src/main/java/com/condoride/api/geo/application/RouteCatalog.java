package com.condoride.api.geo.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.geo.domain.RouteStatus;
import com.condoride.api.geo.infrastructure.RouteStore;
import com.condoride.jooq.geo.tables.records.RouteServiceWindowsRecord;
import com.condoride.jooq.geo.tables.records.RouteVersionsRecord;
import com.condoride.jooq.geo.tables.records.RoutesRecord;

import org.springframework.stereotype.Service;

/**
 * Registered routes for other modules, looked up by version: rides keep the version they were published on, whatever
 * happens to the route later.
 */
@Service
public class RouteCatalog {

	private final RouteStore routes;

	private final Clock clock;

	RouteCatalog(RouteStore routes, Clock clock) {
		this.routes = routes;
		this.clock = clock;
	}

	public Optional<RouteVersion> find(UUID versionId) {
		return Optional.ofNullable(findAll(Set.of(versionId)).get(versionId));
	}

	/** By version id; unknown ids are left out. */
	public Map<UUID, RouteVersion> findAll(Collection<UUID> versionIds) {
		return versionIds.isEmpty() ? Map.of() : load(routes.versionsByIds(versionIds));
	}

	/** The newest version of the route that is already in effect. */
	public Optional<RouteVersion> current(UUID routeId) {
		RouteVersionsRecord version = routes.currentVersions(List.of(routeId), clock.instant()).get(routeId);
		return version == null ? Optional.empty() : Optional.of(load(List.of(version)).get(version.getId()));
	}

	/** The version in effect of every ACTIVE route that has one, in the order of the codes. */
	public List<RouteVersion> active() {
		List<UUID> ids = routes.findAll(null, List.of(RouteStatus.ACTIVE)).stream().map(RoutesRecord::getId).toList();
		return load(List.copyOf(routes.currentVersions(ids, clock.instant()).values())).values()
			.stream()
			.sorted(Comparator.comparing(version -> version.route().code()))
			.toList();
	}

	/**
	 * The ACTIVE routes that go from one of these places to another: collecting at an origin, and dropping off at a
	 * destination after it.
	 */
	public Set<UUID> between(Collection<UUID> origins, Collection<UUID> destinations) {
		return origins.isEmpty() || destinations.isEmpty() ? Set.of()
				: routes.activeBetween(origins, destinations, clock.instant());
	}

	/** Routes that start in the community, and those that come back to it. */
	public Set<UUID> ofCommunity(UUID communityId) {
		return routes.idsOfCommunity(communityId);
	}

	/** The route of every version of these routes, past ones included, by version id. */
	public Map<UUID, UUID> versionsOf(Collection<UUID> routeIds) {
		return routeIds.isEmpty() ? Map.of() : routes.versionRoutes(routeIds);
	}

	/** Every version of an ACTIVE route, past ones included; empty for any other route. */
	public List<UUID> versionsOfActive(UUID routeId) {
		return routes.find(routeId)
			.filter(route -> RouteStatus.ACTIVE.name().equals(route.getStatus()))
			.map(route -> routes.versionIds(routeId))
			.orElse(List.of());
	}

	/** Every version of a route, whatever its status; empty for an unknown route. */
	public List<UUID> versions(UUID routeId) {
		return routes.versionIds(routeId);
	}

	/** By route id, whatever its status; unknown ids are left out. */
	public Map<UUID, Route> routes(Collection<UUID> routeIds) {
		return routeIds.isEmpty() ? Map.of() : routes.findByIds(routeIds)
			.stream()
			.collect(Collectors.toMap(RoutesRecord::getId, RouteCatalog::route));
	}

	/** The line of an existing version, to locate vehicles on it. */
	public RouteLine line(UUID versionId) {
		RouteVersionsRecord version = routes.versionsByIds(List.of(versionId)).getFirst();
		return new RouteLine(version.getGeometry(), version.getDistanceM());
	}

	/** The line of an existing version. */
	public LineGeometry geometry(UUID versionId) {
		return LineGeometry.of(routes.versionsByIds(List.of(versionId)).getFirst().getGeometry());
	}

	private Map<UUID, RouteVersion> load(List<RouteVersionsRecord> versions) {
		Set<UUID> routeIds = versions.stream().map(RouteVersionsRecord::getRouteId).collect(Collectors.toSet());
		Map<UUID, RoutesRecord> byId = routes.findByIds(routeIds)
			.stream()
			.collect(Collectors.toMap(RoutesRecord::getId, Function.identity()));
		Map<UUID, RouteVersionsRecord> current = routes.currentVersions(routeIds, clock.instant());
		Map<UUID, List<RouteViews.Location>> locations = routes
			.locations(versions.stream().map(RouteVersionsRecord::getId).toList());
		Map<UUID, List<RouteServiceWindowsRecord>> windows = routes.serviceWindows(routeIds);
		return versions.stream()
			.map(version -> new RouteVersion(version.getId(), version.getVersion(),
					current.containsKey(version.getRouteId())
							&& current.get(version.getRouteId()).getId().equals(version.getId()),
					route(byId.get(version.getRouteId())),
					locations.getOrDefault(version.getId(), List.of()).stream().map(RouteCatalog::stop).toList(),
					windows.getOrDefault(version.getRouteId(), List.of()).stream().map(RouteCatalog::window).toList()))
			.collect(Collectors.toMap(RouteVersion::id, Function.identity()));
	}

	private static Route route(RoutesRecord row) {
		return new Route(row.getId(), row.getCode(), row.getNameEn(), row.getNameAm(), row.getDirectionType(),
				row.getOriginCommunityId(), RouteStatus.ACTIVE.name().equals(row.getStatus()));
	}

	private static Stop stop(RouteViews.Location location) {
		return new Stop(location.seq(), location.placeId(), location.place().nameEn(), location.place().nameAm(),
				location.offsetM(), location.typicalOffsetS(), location.pickupAllowed(), location.dropoffAllowed());
	}

	private static Window window(RouteServiceWindowsRecord row) {
		return new Window(DayOfWeek.of(row.getWeekday()), row.getStartsAt(), row.getEndsAt());
	}

	/**
	 * @param current whether this is the version in effect now
	 * @param stops in route order, {@code seq} from 0
	 * @param windows weekly service hours of the route; empty means at any time
	 */
	public record RouteVersion(UUID id, int version, boolean current, Route route, List<Stop> stops,
			List<Window> windows) {
	}

	/** @param directionType OUTBOUND, RETURN or OTHER */
	public record Route(UUID id, String code, String nameEn, String nameAm, String directionType,
			UUID originCommunityId, boolean active) {
	}

	/** @param typicalOffsetS typical seconds from the first stop */
	public record Stop(int seq, UUID placeId, String nameEn, String nameAm, int offsetM, int typicalOffsetS,
			boolean pickupAllowed, boolean dropoffAllowed) {
	}

	/** Addis Ababa wall-clock time. */
	public record Window(DayOfWeek day, LocalTime start, LocalTime end) {

		/** Both ends included. */
		public boolean contains(DayOfWeek weekday, LocalTime time) {
			return day == weekday && !time.isBefore(start) && !time.isAfter(end);
		}

	}

}
