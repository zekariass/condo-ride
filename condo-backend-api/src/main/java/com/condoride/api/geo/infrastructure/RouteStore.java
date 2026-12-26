package com.condoride.api.geo.infrastructure;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.RouteCatalog.Window;
import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.geo.application.RouteViews.PlaceBrief;
import com.condoride.api.geo.domain.GeoTypes.PlaceType;
import com.condoride.api.geo.domain.RouteStatus;
import com.condoride.jooq.geo.tables.RouteLocations;
import com.condoride.jooq.geo.tables.RouteVersions;
import com.condoride.jooq.geo.tables.records.RouteLocationsRecord;
import com.condoride.jooq.geo.tables.records.RoutePeakWindowsRecord;
import com.condoride.jooq.geo.tables.records.RouteServiceWindowsRecord;
import com.condoride.jooq.geo.tables.records.RouteVersionsRecord;
import com.condoride.jooq.geo.tables.records.RoutesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.geo.Tables.PLACES;
import static com.condoride.jooq.geo.Tables.ROUTES;
import static com.condoride.jooq.geo.Tables.ROUTE_LOCATIONS;
import static com.condoride.jooq.geo.Tables.ROUTE_PEAK_WINDOWS;
import static com.condoride.jooq.geo.Tables.ROUTE_SERVICE_WINDOWS;
import static com.condoride.jooq.geo.Tables.ROUTE_VERSIONS;

/** Routes, their immutable versions with ordered locations, and service windows. */
@Repository
public class RouteStore {

	private final DSLContext db;

	RouteStore(DSLContext db) {
		this.db = db;
	}

	/** @param communityId and {@code statuses}: {@code null} for no filter */
	public List<RoutesRecord> findAll(UUID communityId, Collection<RouteStatus> statuses) {
		Condition condition = DSL.noCondition();
		if (communityId != null) {
			condition = condition.and(ROUTES.ORIGIN_COMMUNITY_ID.eq(communityId));
		}
		if (statuses != null) {
			condition = condition.and(ROUTES.STATUS.in(statuses.stream().map(Enum::name).toList()));
		}
		return db.selectFrom(ROUTES).where(condition).orderBy(ROUTES.CODE).fetch();
	}

	public Optional<RoutesRecord> find(UUID id) {
		return db.selectFrom(ROUTES).where(ROUTES.ID.eq(id)).fetchOptional();
	}

	public List<RoutesRecord> findByIds(Collection<UUID> ids) {
		return db.selectFrom(ROUTES).where(ROUTES.ID.in(ids)).fetch();
	}

	public List<RouteVersionsRecord> versionsByIds(Collection<UUID> versionIds) {
		return db.selectFrom(ROUTE_VERSIONS).where(ROUTE_VERSIONS.ID.in(versionIds)).fetch();
	}

	/** Of the community itself, and the reverse routes of those. */
	public Set<UUID> idsOfCommunity(UUID communityId) {
		var there = ROUTES.as("there");
		return db.select(ROUTES.ID)
			.from(ROUTES)
			.where(ROUTES.ORIGIN_COMMUNITY_ID.eq(communityId))
			.or(DSL.exists(DSL.selectOne()
				.from(there)
				.where(there.ID.eq(ROUTES.REVERSE_ROUTE_ID))
				.and(there.ORIGIN_COMMUNITY_ID.eq(communityId))))
			.fetchSet(ROUTES.ID);
	}

	public Optional<RoutesRecord> findByCode(String code) {
		return db.selectFrom(ROUTES).where(ROUTES.CODE.eq(code)).fetchOptional();
	}

	/** Locks the routes in id order, so two concurrent link changes cannot deadlock. */
	public List<RoutesRecord> lockAll(Collection<UUID> ids) {
		return db.selectFrom(ROUTES).where(ROUTES.ID.in(ids)).orderBy(ROUTES.ID).forUpdate().fetch();
	}

	public Optional<RoutesRecord> lock(UUID id) {
		return db.selectFrom(ROUTES).where(ROUTES.ID.eq(id)).forUpdate().fetchOptional();
	}

	public void insert(RoutesRecord route) {
		db.insertInto(ROUTES).set(route).execute();
	}

	public void update(UUID id, String nameEn, String nameAm, String directionType, String status, Instant now) {
		db.update(ROUTES)
			.set(ROUTES.NAME_EN, nameEn)
			.set(ROUTES.NAME_AM, nameAm)
			.set(ROUTES.DIRECTION_TYPE, directionType)
			.set(ROUTES.STATUS, status)
			.set(ROUTES.UPDATED_AT, now)
			.where(ROUTES.ID.eq(id))
			.execute();
	}

	public void setReverse(UUID id, UUID reverseRouteId, Instant now) {
		db.update(ROUTES)
			.set(ROUTES.REVERSE_ROUTE_ID, reverseRouteId)
			.set(ROUTES.UPDATED_AT, now)
			.where(ROUTES.ID.eq(id))
			.execute();
	}

	public void touch(UUID id, Instant now) {
		db.update(ROUTES).set(ROUTES.UPDATED_AT, now).where(ROUTES.ID.eq(id)).execute();
	}

	/** The newest version of each route that is already in effect at {@code now}. */
	public Map<UUID, RouteVersionsRecord> currentVersions(Collection<UUID> routeIds, Instant now) {
		if (routeIds.isEmpty()) {
			return Map.of();
		}
		return db.select(ROUTE_VERSIONS.fields())
			.distinctOn(ROUTE_VERSIONS.ROUTE_ID)
			.from(ROUTE_VERSIONS)
			.where(ROUTE_VERSIONS.ROUTE_ID.in(routeIds))
			.and(ROUTE_VERSIONS.EFFECTIVE_FROM.le(now))
			.orderBy(ROUTE_VERSIONS.ROUTE_ID, ROUTE_VERSIONS.EFFECTIVE_FROM.desc(), ROUTE_VERSIONS.VERSION.desc())
			.fetchInto(ROUTE_VERSIONS)
			.intoMap(ROUTE_VERSIONS.ROUTE_ID);
	}

	/**
	 * Codes of the ACTIVE routes whose current version stops at the place: at all when {@code anyUse}, else where it
	 * picks up ({@code pickup}) or drops off ({@code dropoff}) there.
	 */
	public List<String> activeRouteCodesUsing(UUID placeId, boolean anyUse, boolean pickup, boolean dropoff,
			Instant now) {
		var current = db.select(ROUTE_VERSIONS.ID, ROUTE_VERSIONS.ROUTE_ID)
			.distinctOn(ROUTE_VERSIONS.ROUTE_ID)
			.from(ROUTE_VERSIONS)
			.where(ROUTE_VERSIONS.EFFECTIVE_FROM.le(now))
			.orderBy(ROUTE_VERSIONS.ROUTE_ID, ROUTE_VERSIONS.EFFECTIVE_FROM.desc(), ROUTE_VERSIONS.VERSION.desc())
			.asTable("current_version");
		Condition use = anyUse ? DSL.noCondition() : DSL.falseCondition();
		if (!anyUse && pickup) {
			use = use.or(ROUTE_LOCATIONS.PICKUP_ALLOWED.isTrue());
		}
		if (!anyUse && dropoff) {
			use = use.or(ROUTE_LOCATIONS.DROPOFF_ALLOWED.isTrue());
		}
		return db.select(ROUTES.CODE)
			.from(ROUTES)
			.join(current)
			.on(current.field(ROUTE_VERSIONS.ROUTE_ID).eq(ROUTES.ID))
			.join(ROUTE_LOCATIONS)
			.on(ROUTE_LOCATIONS.ROUTE_VERSION_ID.eq(current.field(ROUTE_VERSIONS.ID)))
			.where(ROUTES.STATUS.eq(RouteStatus.ACTIVE.name()))
			.and(ROUTE_LOCATIONS.PLACE_ID.eq(placeId))
			.and(use)
			.orderBy(ROUTES.CODE)
			.fetch(ROUTES.CODE);
	}

	public boolean hasVersion(UUID routeId) {
		return db.fetchExists(ROUTE_VERSIONS, ROUTE_VERSIONS.ROUTE_ID.eq(routeId));
	}

	public List<RouteVersionsRecord> versions(UUID routeId) {
		return db.selectFrom(ROUTE_VERSIONS)
			.where(ROUTE_VERSIONS.ROUTE_ID.eq(routeId))
			.orderBy(ROUTE_VERSIONS.VERSION.desc())
			.fetch();
	}

	public List<UUID> versionIds(UUID routeId) {
		return db.select(ROUTE_VERSIONS.ID)
			.from(ROUTE_VERSIONS)
			.where(ROUTE_VERSIONS.ROUTE_ID.eq(routeId))
			.fetch(ROUTE_VERSIONS.ID);
	}

	public int nextVersion(UUID routeId) {
		Integer max = db.select(DSL.max(ROUTE_VERSIONS.VERSION))
			.from(ROUTE_VERSIONS)
			.where(ROUTE_VERSIONS.ROUTE_ID.eq(routeId))
			.fetchOne(0, Integer.class);
		return max == null ? 1 : max + 1;
	}

	public Map<UUID, Integer> stopCounts(Collection<UUID> versionIds) {
		if (versionIds.isEmpty()) {
			return Map.of();
		}
		return db.select(ROUTE_LOCATIONS.ROUTE_VERSION_ID, DSL.count())
			.from(ROUTE_LOCATIONS)
			.where(ROUTE_LOCATIONS.ROUTE_VERSION_ID.in(versionIds))
			.groupBy(ROUTE_LOCATIONS.ROUTE_VERSION_ID)
			.fetchMap(ROUTE_LOCATIONS.ROUTE_VERSION_ID, DSL.count());
	}

	public void insertVersion(RouteVersionsRecord version, List<RouteLocationsRecord> locations) {
		db.insertInto(ROUTE_VERSIONS).set(version).execute();
		db.batchInsert(locations).execute();
	}

	public RouteVersionsRecord newVersionRecord() {
		return db.newRecord(ROUTE_VERSIONS);
	}

	public RouteLocationsRecord newLocationRecord() {
		return db.newRecord(ROUTE_LOCATIONS);
	}

	public RoutesRecord newRouteRecord() {
		return db.newRecord(ROUTES);
	}

	/** Ordered locations of the given versions, with their place names, by version id. */
	public Map<UUID, List<Location>> locations(Collection<UUID> versionIds) {
		if (versionIds.isEmpty()) {
			return Map.of();
		}
		return db.select(ROUTE_LOCATIONS.ROUTE_VERSION_ID, ROUTE_LOCATIONS.SEQ, ROUTE_LOCATIONS.PLACE_ID,
				ROUTE_LOCATIONS.OFFSET_M, ROUTE_LOCATIONS.TYPICAL_OFFSET_S, ROUTE_LOCATIONS.PICKUP_ALLOWED,
				ROUTE_LOCATIONS.DROPOFF_ALLOWED, PLACES.NAME_EN, PLACES.NAME_AM, PLACES.PLACE_TYPE, PLACES.LOCATION)
			.from(ROUTE_LOCATIONS)
			.join(PLACES)
			.on(PLACES.ID.eq(ROUTE_LOCATIONS.PLACE_ID))
			.where(ROUTE_LOCATIONS.ROUTE_VERSION_ID.in(versionIds))
			.orderBy(ROUTE_LOCATIONS.ROUTE_VERSION_ID, ROUTE_LOCATIONS.SEQ)
			.fetch()
			.stream()
			.collect(Collectors.groupingBy(row -> row.get(ROUTE_LOCATIONS.ROUTE_VERSION_ID),
					Collectors.mapping(row -> new Location(row.get(ROUTE_LOCATIONS.SEQ), row.get(ROUTE_LOCATIONS.PLACE_ID),
							new PlaceBrief(row.get(PLACES.NAME_EN), row.get(PLACES.NAME_AM),
									PlaceType.valueOf(row.get(PLACES.PLACE_TYPE)), LatLng.of(row.get(PLACES.LOCATION))),
							row.get(ROUTE_LOCATIONS.OFFSET_M), row.get(ROUTE_LOCATIONS.TYPICAL_OFFSET_S),
							row.get(ROUTE_LOCATIONS.PICKUP_ALLOWED), row.get(ROUTE_LOCATIONS.DROPOFF_ALLOWED)),
							Collectors.toList())));
	}

	public Map<UUID, List<RouteServiceWindowsRecord>> serviceWindows(Collection<UUID> routeIds) {
		if (routeIds.isEmpty()) {
			return Map.of();
		}
		return db.selectFrom(ROUTE_SERVICE_WINDOWS)
			.where(ROUTE_SERVICE_WINDOWS.ROUTE_ID.in(routeIds))
			.orderBy(ROUTE_SERVICE_WINDOWS.WEEKDAY, ROUTE_SERVICE_WINDOWS.STARTS_AT)
			.fetch()
			.stream()
			.collect(Collectors.groupingBy(RouteServiceWindowsRecord::getRouteId));
	}

	public void replaceServiceWindows(UUID routeId, List<RouteServiceWindowsRecord> windows) {
		db.deleteFrom(ROUTE_SERVICE_WINDOWS).where(ROUTE_SERVICE_WINDOWS.ROUTE_ID.eq(routeId)).execute();
		if (!windows.isEmpty()) {
			db.batchInsert(windows).execute();
		}
	}

	public RouteServiceWindowsRecord newServiceWindowRecord() {
		return db.newRecord(ROUTE_SERVICE_WINDOWS);
	}

	/** The routes' own ones, in the order of the week; routes without any are left out. */
	public Map<UUID, List<Window>> peakWindows(Collection<UUID> routeIds) {
		return routeIds.isEmpty() ? Map.of()
				: db.selectFrom(ROUTE_PEAK_WINDOWS)
					.where(ROUTE_PEAK_WINDOWS.ROUTE_ID.in(routeIds))
					.orderBy(ROUTE_PEAK_WINDOWS.WEEKDAY, ROUTE_PEAK_WINDOWS.STARTS_AT)
					.fetchGroups(ROUTE_PEAK_WINDOWS.ROUTE_ID,
							row -> new Window(DayOfWeek.of(row.getWeekday()), row.getStartsAt(), row.getEndsAt()));
	}

	public void replacePeakWindows(UUID routeId, boolean own, List<Window> windows, Instant now) {
		db.deleteFrom(ROUTE_PEAK_WINDOWS).where(ROUTE_PEAK_WINDOWS.ROUTE_ID.eq(routeId)).execute();
		if (!windows.isEmpty()) {
			db.batchInsert(windows.stream()
				.map(window -> new RoutePeakWindowsRecord().setRouteId(routeId)
					.setWeekday((short) window.day().getValue())
					.setStartsAt(window.start())
					.setEndsAt(window.end()))
				.toList()).execute();
		}
		db.update(ROUTES)
			.set(ROUTES.OWN_PEAK_HOURS, own)
			.set(ROUTES.UPDATED_AT, now)
			.where(ROUTES.ID.eq(routeId))
			.execute();
	}

	/** ACTIVE routes whose current version collects at one of the origins and later drops off at a destination. */
	public Set<UUID> activeBetween(Collection<UUID> origins, Collection<UUID> destinations, Instant now) {
		RouteLocations pickup = ROUTE_LOCATIONS.as("pickup");
		RouteLocations dropoff = ROUTE_LOCATIONS.as("dropoff");
		RouteVersions newer = ROUTE_VERSIONS.as("newer");
		return db.selectDistinct(ROUTES.ID)
			.from(pickup)
			.join(dropoff)
			.on(dropoff.ROUTE_VERSION_ID.eq(pickup.ROUTE_VERSION_ID))
			.and(dropoff.SEQ.gt(pickup.SEQ))
			.join(ROUTE_VERSIONS)
			.on(ROUTE_VERSIONS.ID.eq(pickup.ROUTE_VERSION_ID))
			.join(ROUTES)
			.on(ROUTES.ID.eq(ROUTE_VERSIONS.ROUTE_ID))
			.where(pickup.PLACE_ID.eq(DSL.any(origins.toArray(UUID[]::new))))
			.and(pickup.PICKUP_ALLOWED.isTrue())
			.and(dropoff.PLACE_ID.eq(DSL.any(destinations.toArray(UUID[]::new))))
			.and(dropoff.DROPOFF_ALLOWED.isTrue())
			.and(ROUTES.STATUS.eq(RouteStatus.ACTIVE.name()))
			// The current version, as in currentVersions.
			.and(ROUTE_VERSIONS.ID.eq(DSL.select(newer.ID)
				.from(newer)
				.where(newer.ROUTE_ID.eq(ROUTES.ID))
				.and(newer.EFFECTIVE_FROM.le(now))
				.orderBy(newer.EFFECTIVE_FROM.desc(), newer.VERSION.desc())
				.limit(1)))
			.fetchSet(ROUTES.ID);
	}

	/** The route of every version of these routes, by version id. */
	public Map<UUID, UUID> versionRoutes(Collection<UUID> routeIds) {
		return db.select(ROUTE_VERSIONS.ID, ROUTE_VERSIONS.ROUTE_ID)
			.from(ROUTE_VERSIONS)
			.where(ROUTE_VERSIONS.ROUTE_ID.in(routeIds))
			.fetchMap(ROUTE_VERSIONS.ID, ROUTE_VERSIONS.ROUTE_ID);
	}

	/**
	 * Where each point lies along {@code line}, as fractions 0…1 that never decrease: each point is located with
	 * {@code ST_LineLocatePoint} on the part of the line after the previous point, so a line that passes near a
	 * later stop early (a loop) cannot put that stop before an earlier one.
	 */
	public List<Double> lineFractions(LineString line, List<Point> points) {
		List<Double> fractions = new ArrayList<>(points.size());
		double previous = 0;
		for (Point point : points) {
			double fraction;
			if (previous >= 1 - 1e-9) {
				fraction = 1;
			}
			else {
				Double local = db
					.select(DSL.field("ST_LineLocatePoint(ST_LineSubstring({0}, {1}, 1), {2})", Double.class,
							DSL.val(line, ROUTE_VERSIONS.GEOMETRY.getDataType()), DSL.val(previous),
							DSL.val(point, ROUTE_VERSIONS.GEOMETRY.getDataType())))
					.fetchOne(0, Double.class);
				fraction = previous + (local == null ? 0 : local) * (1 - previous);
			}
			fractions.add(fraction);
			previous = fraction;
		}
		return List.copyOf(fractions);
	}

}
