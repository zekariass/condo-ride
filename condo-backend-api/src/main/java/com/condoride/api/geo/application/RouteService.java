package com.condoride.api.geo.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Stream;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.geo.application.GeoCommands.LocationInput;
import com.condoride.api.geo.application.GeoCommands.NewRoute;
import com.condoride.api.geo.application.GeoCommands.NewVersion;
import com.condoride.api.geo.application.GeoCommands.RouteChanges;
import com.condoride.api.geo.application.GeoCommands.ServiceWindowInput;
import com.condoride.api.geo.application.RoutePlanner.Plan;
import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.geo.application.RouteViews.Preview;
import com.condoride.api.geo.application.RouteViews.PreviewLocation;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.geo.application.RouteViews.RouteSummary;
import com.condoride.api.geo.application.RouteViews.ServiceWindow;
import com.condoride.api.geo.application.RouteViews.Version;
import com.condoride.api.geo.application.RouteViews.VersionSummary;
import com.condoride.api.geo.application.RoutingProvider.Source;
import com.condoride.api.geo.domain.GeoTypes.DirectionType;
import com.condoride.api.geo.domain.GeoTypes.PlaceStatus;
import com.condoride.api.geo.domain.RouteOffsets.Offset;
import com.condoride.api.geo.domain.RouteStatus;
import com.condoride.api.geo.infrastructure.CommunityStore;
import com.condoride.api.geo.infrastructure.PlaceStore;
import com.condoride.api.geo.infrastructure.RouteStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.jooq.geo.tables.records.RouteLocationsRecord;
import com.condoride.jooq.geo.tables.records.RouteServiceWindowsRecord;
import com.condoride.jooq.geo.tables.records.RouteVersionsRecord;
import com.condoride.jooq.geo.tables.records.RoutesRecord;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registered routes (database design §6): a route has immutable versions, each with ordered locations, pickup and
 * drop-off permissions and offsets along the routed line; a reverse-route link; weekly service windows.
 *
 * <p>Status: DRAFT → ACTIVE (needs a version), ACTIVE ↔ PAUSED, any → RETIRED. Routing calls happen before the
 * transaction opens, so a slow routing provider never holds row locks.
 */
@Service
public class RouteService {

	public static final int MIN_LOCATIONS = 2;

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	/** An effective-from time this far in the past is still accepted (client clock skew). */
	private static final Duration PAST_TOLERANCE = Duration.ofMinutes(5);

	private final RouteStore routes;

	private final PlaceStore places;

	private final CommunityStore communities;

	private final RoutePlanner planner;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	private final Clock clock;

	RouteService(RouteStore routes, PlaceStore places, CommunityStore communities, RoutePlanner planner,
			AuditTrail audit, TransactionTemplate tx, Clock clock) {
		this.routes = routes;
		this.places = places;
		this.communities = communities;
		this.planner = planner;
		this.audit = audit;
		this.tx = tx;
		this.clock = clock;
	}

	// ---------------------------------------------------------------------------------------------- reads

	/** Admin list ({@code GET /admin/v1/routes}). */
	public List<RouteSummary> list(UUID communityId, RouteStatus status) {
		return summaries(routes.findAll(communityId, status == null ? null : List.of(status)));
	}

	/** Rider/driver list ({@code GET /v1/routes}): ACTIVE routes that have a version in effect. */
	public List<RouteDetail> listPublic(UUID communityId) {
		return details(routes.findAll(communityId, List.of(RouteStatus.ACTIVE))).stream()
			.filter(route -> route.currentVersion() != null)
			.toList();
	}

	public RouteDetail get(UUID id) {
		RoutesRecord route = routes.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		return details(List.of(route)).getFirst();
	}

	/** {@code GET /v1/routes/{id}/locations}: only for ACTIVE routes with a version in effect. */
	public List<Location> publicLocations(UUID id) {
		RouteDetail route = routes.find(id)
			.filter(row -> RouteStatus.ACTIVE.name().equals(row.getStatus()))
			.map(row -> details(List.of(row)).getFirst())
			.filter(detail -> detail.currentVersion() != null)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		return route.locations();
	}

	/** All versions, newest first. */
	public List<Version> versions(UUID id) {
		routes.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		List<RouteVersionsRecord> versions = routes.versions(id);
		RouteVersionsRecord current = routes.currentVersions(List.of(id), clock.instant()).get(id);
		Map<UUID, Integer> stops = routes.stopCounts(versions.stream().map(RouteVersionsRecord::getId).toList());
		return versions.stream()
			.map(v -> new Version(v.getId(), v.getVersion(), v.getDistanceM(), v.getTypicalDurationS(),
					v.getEffectiveFrom(), Source.valueOf(v.getRoutingSource()), v.getApprovedBy(), v.getCreatedAt(),
					stops.getOrDefault(v.getId(), 0), current != null && current.getId().equals(v.getId())))
			.toList();
	}

	// ---------------------------------------------------------------------------------------------- changes

	public RouteSummary create(Actor actor, NewRoute request) {
		Instant now = clock.instant();
		try {
			return tx.execute(status -> {
				if (routes.findByCode(request.code()).isPresent()) {
					throw codeTaken();
				}
				if (request.originCommunityId() != null && !communities.exists(request.originCommunityId())) {
					throw FieldErrors.of("originCommunityId", "unknown community");
				}
				RoutesRecord route = routes.newRouteRecord()
					.setId(Ids.newId())
					.setCode(request.code())
					.setNameEn(request.nameEn().strip())
					.setNameAm(request.nameAm().strip())
					.setOriginCommunityId(request.originCommunityId())
					.setDirectionType(request.directionType().name())
					.setStatus(RouteStatus.DRAFT.name())
					.setCreatedAt(now)
					.setUpdatedAt(now);
				routes.insert(route);
				RouteSummary summary = summaries(List.of(route)).getFirst();
				audit.record(actor.entry("GEO_ROUTE_CREATED", "ROUTE", route.getId()).after(summary));
				return summary;
			});
		}
		catch (DuplicateKeyException ex) {
			throw codeTaken();
		}
	}

	public RouteSummary update(Actor actor, UUID id, RouteChanges changes) {
		Instant now = clock.instant();
		return tx.execute(status -> {
			RoutesRecord route = routes.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			RouteSummary before = summaries(List.of(route)).getFirst();
			RouteStatus current = RouteStatus.valueOf(route.getStatus());
			RouteStatus target = changes.status() == null ? current : changes.status();
			if (!current.canMoveTo(target)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.route.statusTransition", current, target);
			}
			if (target != current && target.needsVersion() && !routes.hasVersion(id)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.route.needsVersion");
			}
			if (target != current && target == RouteStatus.ACTIVE) {
				requirePlacesInService(id);
			}
			DirectionType direction = changes.directionType() == null ? DirectionType.valueOf(route.getDirectionType())
					: changes.directionType();
			routes.update(id, Strings.orStripped(changes.nameEn(), route.getNameEn()),
					Strings.orStripped(changes.nameAm(), route.getNameAm()), direction.name(), target.name(), now);
			RouteSummary after = summaries(List.of(routes.find(id).orElseThrow())).getFirst();
			audit.record(actor.entry("GEO_ROUTE_UPDATED", "ROUTE", id).before(before).after(after));
			return after;
		});
	}

	/**
	 * Creates the next immutable version from ordered locations: validates them, routes the line through the
	 * places and stores the offsets. Effective at once unless {@code effectiveFrom} is later.
	 */
	public RouteDetail createVersion(Actor actor, UUID id, NewVersion request) {
		Instant now = clock.instant();
		RoutesRecord existing = routes.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		requireNotRetired(existing);
		Instant effectiveFrom = request.effectiveFrom() == null ? now : request.effectiveFrom();
		FieldErrors errors = new FieldErrors();
		if (effectiveFrom.isBefore(now.minus(PAST_TOLERANCE))) {
			errors.add("effectiveFrom", "must not be in the past");
		}
		List<PlaceView> ordered = validateLocations(request.locations(), true, errors, places::findAll);
		errors.throwIfAny();
		Plan plan = planner.plan(ordered.stream().map(place -> place.location().toPoint()).toList());

		return tx.execute(status -> {
			RoutesRecord route = routes.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			requireNotRetired(route);
			// Again under lock: a place may have been suspended, or lost a permission, while the line was routed.
			FieldErrors changed = new FieldErrors();
			validateLocations(request.locations(), true, changed, places::lockAllShared);
			changed.throwIfAny();
			RouteVersionsRecord version = routes.newVersionRecord()
				.setId(Ids.newId())
				.setRouteId(id)
				.setVersion(routes.nextVersion(id))
				.setGeometry(plan.path().geometry())
				.setDistanceM(plan.path().distanceM())
				.setTypicalDurationS(plan.path().durationS())
				.setRoutingSource(plan.path().source().name())
				.setEffectiveFrom(effectiveFrom)
				.setApprovedBy(actor.staffId())
				.setCreatedAt(now);
			List<RouteLocationsRecord> locations = new ArrayList<>();
			for (int i = 0; i < ordered.size(); i++) {
				LocationInput input = request.locations().get(i);
				Offset offset = plan.offsets().get(i);
				locations.add(routes.newLocationRecord()
					.setRouteVersionId(version.getId())
					.setSeq((short) i)
					.setPlaceId(input.placeId())
					.setOffsetM(offset.metres())
					.setTypicalOffsetS(offset.seconds())
					.setPickupAllowed(input.pickupAllowed())
					.setDropoffAllowed(input.dropoffAllowed()));
			}
			routes.insertVersion(version, locations);
			routes.touch(id, now);
			audit.record(actor.entry("GEO_ROUTE_VERSION_CREATED", "ROUTE", id)
				.after(new VersionAudit(versionSummary(version), locations.stream()
					.map(l -> new PreviewLocation(l.getSeq(), l.getPlaceId(), l.getOffsetM(), l.getTypicalOffsetS()))
					.toList())));
			return details(List.of(routes.find(id).orElseThrow())).getFirst();
		});
	}

	/**
	 * {@code POST /admin/v1/routes/preview}: the line and offsets the editor draws; nothing is saved. Only the
	 * structural rules apply (at least two known places, none repeated), so a draft can be drawn while its
	 * permissions are still being fixed; saving a version checks every rule.
	 */
	public Preview preview(List<LocationInput> locations) {
		FieldErrors errors = new FieldErrors();
		List<PlaceView> ordered = validateLocations(locations, false, errors, places::findAll);
		errors.throwIfAny();
		Plan plan = planner.plan(ordered.stream().map(place -> place.location().toPoint()).toList());
		List<PreviewLocation> previewLocations = new ArrayList<>();
		for (int i = 0; i < ordered.size(); i++) {
			Offset offset = plan.offsets().get(i);
			previewLocations.add(new PreviewLocation(i, ordered.get(i).id(), offset.metres(), offset.seconds()));
		}
		return new Preview(LineGeometry.of(plan.path().geometry()), plan.path().distanceM(), plan.path().durationS(),
				plan.path().source(), previewLocations);
	}

	/**
	 * Links two routes as each other's reverse (outbound/return), on both routes. Earlier links of either route are
	 * removed. {@code null} removes the link of {@code id} and of its current partner.
	 */
	public RouteSummary setReverse(Actor actor, UUID id, UUID reverseRouteId) {
		if (id.equals(reverseRouteId)) {
			throw FieldErrors.of("reverseRouteId", "a route cannot be its own reverse");
		}
		Instant now = clock.instant();
		return tx.execute(status -> {
			RoutesRecord route = routes.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			RoutesRecord partner = reverseRouteId == null ? null : routes.find(reverseRouteId)
				.orElseThrow(() -> FieldErrors.of("reverseRouteId", "unknown route"));
			Set<UUID> affected = new LinkedHashSet<>();
			Stream.of(route, partner).filter(Objects::nonNull).forEach(r -> {
				affected.add(r.getId());
				if (r.getReverseRouteId() != null) {
					affected.add(r.getReverseRouteId());
				}
			});
			Map<UUID, RoutesRecord> locked = new java.util.HashMap<>();
			routes.lockAll(affected).forEach(r -> locked.put(r.getId(), r));
			RoutesRecord lockedRoute = locked.get(id);
			RoutesRecord lockedPartner = reverseRouteId == null ? null : locked.get(reverseRouteId);
			if (lockedRoute == null || (reverseRouteId != null && lockedPartner == null)) {
				throw new ApiException(ErrorCode.NOT_FOUND);
			}
			if (lockedPartner != null && RouteStatus.RETIRED.name().equals(lockedPartner.getStatus())) {
				throw FieldErrors.of("reverseRouteId", "the route is retired");
			}
			RouteSummary before = summaries(List.of(lockedRoute)).getFirst();
			// Clear every old link first: the unique index allows each route to be the reverse of only one route.
			for (RoutesRecord r : locked.values()) {
				if (r.getReverseRouteId() != null) {
					routes.setReverse(r.getId(), null, now);
				}
			}
			if (reverseRouteId != null) {
				routes.setReverse(id, reverseRouteId, now);
				routes.setReverse(reverseRouteId, id, now);
			}
			RouteSummary after = summaries(List.of(routes.find(id).orElseThrow())).getFirst();
			audit.record(actor.entry("GEO_ROUTE_REVERSE_LINKED", "ROUTE", id).before(before).after(after));
			return after;
		});
	}

	/** Replaces the weekly service windows (Addis Ababa wall-clock time). */
	public List<ServiceWindow> replaceServiceWindows(Actor actor, UUID id, List<ServiceWindowInput> input) {
		List<RouteCatalog.Window> windows = windows(input, "");
		Instant now = clock.instant();
		return tx.execute(status -> {
			routes.lock(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			List<ServiceWindow> before = windowsOf(id);
			List<RouteServiceWindowsRecord> rows = windows.stream()
				.map(w -> routes.newServiceWindowRecord()
					.setRouteId(id)
					.setWeekday((short) w.day().getValue())
					.setStartsAt(w.start())
					.setEndsAt(w.end()))
				.toList();
			routes.replaceServiceWindows(id, rows);
			routes.touch(id, now);
			List<ServiceWindow> after = windowsOf(id);
			audit.record(actor.entry("GEO_ROUTE_SERVICE_WINDOWS_REPLACED", "ROUTE", id).before(before).after(after));
			return after;
		});
	}

	// ---------------------------------------------------------------------------------------------- rules

	/**
	 * Checks the ordered locations and returns their places in order. {@code full} adds the rules a saved version
	 * must meet: places ACTIVE, first location allows pickup, last allows drop-off, and no permission wider than the
	 * place's own (pickup only where the place allows pickup, which needs the compliance check).
	 */
	private static List<PlaceView> validateLocations(List<LocationInput> locations, boolean full, FieldErrors errors,
			Function<List<UUID>, Map<UUID, PlaceView>> lookup) {
		if (locations == null || locations.size() < MIN_LOCATIONS) {
			errors.add("locations", "at least " + MIN_LOCATIONS + " locations are required");
			return List.of();
		}
		Map<UUID, PlaceView> found = lookup.apply(locations.stream().map(LocationInput::placeId).toList());
		Set<UUID> seen = new HashSet<>();
		List<PlaceView> ordered = new ArrayList<>();
		for (int i = 0; i < locations.size(); i++) {
			LocationInput location = locations.get(i);
			String field = "locations[" + i + "]";
			PlaceView place = found.get(location.placeId());
			if (place == null) {
				errors.add(field + ".placeId", "unknown place");
				continue;
			}
			if (!seen.add(place.id())) {
				errors.add(field + ".placeId", "repeated place");
				continue;
			}
			ordered.add(place);
			if (!full) {
				continue;
			}
			if (place.status() != PlaceStatus.ACTIVE) {
				errors.add(field + ".placeId", "the place is not active");
			}
			if (!location.pickupAllowed() && !location.dropoffAllowed()) {
				errors.add(field, "allow pickup, drop-off or both");
			}
			if (location.pickupAllowed() && (!place.pickupAllowed() || place.complianceCheckedAt() == null)) {
				errors.add(field + ".pickupAllowed", "the place does not allow pickup");
			}
			if (location.dropoffAllowed() && !place.dropoffAllowed()) {
				errors.add(field + ".dropoffAllowed", "the place does not allow drop-off");
			}
		}
		if (full) {
			if (!locations.getFirst().pickupAllowed()) {
				errors.add("locations[0].pickupAllowed", "the first location must allow pickup");
			}
			if (!locations.getLast().dropoffAllowed()) {
				errors.add("locations[" + (locations.size() - 1) + "].dropoffAllowed",
						"the last location must allow drop-off");
			}
		}
		return errors.isEmpty() ? List.copyOf(ordered) : List.of();
	}

	/**
	 * A route that was not ACTIVE did not protect its places, so one of them may have been suspended, or have lost a
	 * permission, in the meantime. Locks the places until the end of the transaction (see {@link PlaceService#update}).
	 */
	private void requirePlacesInService(UUID routeId) {
		RouteVersionsRecord version = routes.currentVersions(List.of(routeId), clock.instant()).get(routeId);
		if (version == null) {
			return;
		}
		List<Location> locations = routes.locations(List.of(version.getId())).getOrDefault(version.getId(), List.of());
		Map<UUID, PlaceView> found = places.lockAllShared(locations.stream().map(Location::placeId).toList());
		List<String> unusable = locations.stream().filter(location -> {
			PlaceView place = found.get(location.placeId());
			return place.status() != PlaceStatus.ACTIVE || (location.pickupAllowed() && !place.pickupAllowed())
					|| (location.dropoffAllowed() && !place.dropoffAllowed());
		}).map(location -> location.place().nameEn()).toList();
		if (!unusable.isEmpty()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.route.placesUnavailable",
					String.join(", ", unusable));
		}
	}

	/**
	 * Times of the week in order, none overlapping another on its day.
	 *
	 * @param field where the list is in the request; empty when it is the request
	 */
	static List<RouteCatalog.Window> windows(List<ServiceWindowInput> input, String field) {
		FieldErrors errors = new FieldErrors();
		List<Window> windows = new ArrayList<>();
		for (int i = 0; i < input.size(); i++) {
			ServiceWindowInput window = input.get(i);
			if (window == null) {
				errors.add(field + "[" + i + "]", "must not be null");
				continue;
			}
			LocalTime start = LocalTime.parse(window.start(), HH_MM);
			LocalTime end = LocalTime.parse(window.end(), HH_MM);
			if (!end.isAfter(start)) {
				errors.add(field + "[" + i + "].end", "must be after start");
				continue;
			}
			windows.add(new Window(i, window.weekday(), start, end));
		}
		windows.sort(Comparator.comparingInt(Window::weekday).thenComparing(Window::start));
		for (int i = 1; i < windows.size(); i++) {
			Window previous = windows.get(i - 1);
			Window current = windows.get(i);
			if (current.weekday() == previous.weekday() && current.start().isBefore(previous.end())) {
				errors.add(field + "[" + current.index() + "]", "overlaps another window on the same day");
			}
		}
		errors.throwIfAny();
		return windows.stream()
			.map(window -> new RouteCatalog.Window(DayOfWeek.of(window.weekday()), window.start(), window.end()))
			.toList();
	}

	private static void requireNotRetired(RoutesRecord route) {
		if (RouteStatus.RETIRED.name().equals(route.getStatus())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.route.retired");
		}
	}

	private static ApiException codeTaken() {
		return Conflicts.taken("code", "problem.route.codeTaken");
	}

	// ---------------------------------------------------------------------------------------------- views

	private List<RouteSummary> summaries(List<RoutesRecord> rows) {
		List<UUID> ids = rows.stream().map(RoutesRecord::getId).toList();
		Map<UUID, RouteVersionsRecord> current = routes.currentVersions(ids, clock.instant());
		Map<UUID, Integer> stops = routes.stopCounts(current.values().stream().map(RouteVersionsRecord::getId).toList());
		return rows.stream().map(row -> {
			RouteVersionsRecord version = current.get(row.getId());
			return new RouteSummary(row.getId(), row.getCode(), row.getNameEn(), row.getNameAm(),
					row.getOriginCommunityId(), DirectionType.valueOf(row.getDirectionType()), row.getReverseRouteId(),
					RouteStatus.valueOf(row.getStatus()), version == null ? 0 : stops.getOrDefault(version.getId(), 0),
					version == null ? null : versionSummary(version));
		}).toList();
	}

	private List<RouteDetail> details(List<RoutesRecord> rows) {
		List<RouteSummary> summaries = summaries(rows);
		List<UUID> ids = rows.stream().map(RoutesRecord::getId).toList();
		Map<UUID, RouteVersionsRecord> current = routes.currentVersions(ids, clock.instant());
		Map<UUID, List<Location>> locations = routes
			.locations(current.values().stream().map(RouteVersionsRecord::getId).toList());
		Map<UUID, List<RouteServiceWindowsRecord>> windows = routes.serviceWindows(ids);
		return summaries.stream().map(summary -> {
			RouteVersionsRecord version = current.get(summary.id());
			return RouteDetail.of(summary, version == null ? null : LineGeometry.of(version.getGeometry()),
					version == null ? List.of() : locations.getOrDefault(version.getId(), List.of()),
					windows.getOrDefault(summary.id(), List.of()).stream().map(RouteService::toView).toList());
		}).toList();
	}

	private List<ServiceWindow> windowsOf(UUID routeId) {
		return routes.serviceWindows(List.of(routeId))
			.getOrDefault(routeId, List.of())
			.stream()
			.map(RouteService::toView)
			.toList();
	}

	private static ServiceWindow toView(RouteServiceWindowsRecord row) {
		return new ServiceWindow(row.getWeekday(), row.getStartsAt().format(HH_MM), row.getEndsAt().format(HH_MM));
	}

	private static VersionSummary versionSummary(RouteVersionsRecord version) {
		return new VersionSummary(version.getId(), version.getVersion(), version.getDistanceM(),
				version.getTypicalDurationS(), version.getEffectiveFrom(), Source.valueOf(version.getRoutingSource()));
	}

	private record Window(int index, int weekday, LocalTime start, LocalTime end) {
	}

	/** Audit view of a new version: its measures and offsets, without the full geometry. */
	private record VersionAudit(VersionSummary version, List<PreviewLocation> locations) {
	}

}
