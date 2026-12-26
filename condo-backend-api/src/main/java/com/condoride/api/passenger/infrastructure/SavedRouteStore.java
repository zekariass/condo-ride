package com.condoride.api.passenger.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.passenger.application.SavedRoute;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.jooq.passenger.tables.records.SavedRoutesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.passenger.Tables.SAVED_ROUTES;

@Repository
public class SavedRouteStore {

	private final DSLContext db;

	SavedRouteStore(DSLContext db) {
		this.db = db;
	}

	/** Until the transaction ends, no other transaction can hold this user's lock. */
	public void lockUser(UUID userId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "passenger.saved-routes:" + userId);
	}

	public List<SavedRoute> list(UUID userId) {
		return db.selectFrom(SAVED_ROUTES)
			.where(SAVED_ROUTES.USER_ID.eq(userId))
			.orderBy(SAVED_ROUTES.CREATED_AT, SAVED_ROUTES.ID)
			.fetch(SavedRouteStore::view);
	}

	public Optional<SavedRoute> find(UUID id) {
		return db.selectFrom(SAVED_ROUTES).where(SAVED_ROUTES.ID.eq(id)).fetchOptional(SavedRouteStore::view);
	}

	public int count(UUID userId) {
		return db.fetchCount(SAVED_ROUTES, SAVED_ROUTES.USER_ID.eq(userId));
	}

	/** Whether the user has another one for the same way, days and window. */
	public boolean hasSame(SavedRoute route) {
		return db.fetchExists(SAVED_ROUTES,
				SAVED_ROUTES.USER_ID.eq(route.userId())
					.and(SAVED_ROUTES.ORIGIN_PLACE_ID.eq(route.originPlaceId()))
					.and(SAVED_ROUTES.DESTINATION_PLACE_ID.eq(route.destinationPlaceId()))
					.and(SAVED_ROUTES.DAYS_OF_WEEK.eq((short) route.daysOfWeek()))
					.and(SAVED_ROUTES.WINDOW_START.eq(route.windowStart()))
					.and(SAVED_ROUTES.WINDOW_END.eq(route.windowEnd()))
					.and(SAVED_ROUTES.ID.ne(route.id())));
	}

	public void insert(SavedRoute route) {
		db.insertInto(SAVED_ROUTES)
			.set(row(route).setId(route.id())
				.setUserId(route.userId())
				.setCreatedAt(route.createdAt())
				.setUpdatedAt(route.createdAt()))
			.execute();
	}

	public void update(SavedRoute route, Instant now) {
		db.update(SAVED_ROUTES).set(row(route).setUpdatedAt(now)).where(SAVED_ROUTES.ID.eq(route.id())).execute();
	}

	public void delete(UUID userId, UUID id) {
		db.deleteFrom(SAVED_ROUTES).where(SAVED_ROUTES.ID.eq(id)).and(SAVED_ROUTES.USER_ID.eq(userId)).execute();
	}

	public List<SavedRoute> alerts(Collection<UUID> origins, Collection<UUID> destinations, Instant from, Instant to,
			UUID after, int limit) {
		return db.selectFrom(SAVED_ROUTES)
			.where(DSL.condition(SAVED_ROUTES.ALERTS_ENABLED))
			.and(SAVED_ROUTES.ORIGIN_PLACE_ID.eq(DSL.any(origins.toArray(UUID[]::new))))
			.and(SAVED_ROUTES.DESTINATION_PLACE_ID.eq(DSL.any(destinations.toArray(UUID[]::new))))
			.and(possible(from, to))
			.and(after == null ? DSL.noCondition() : SAVED_ROUTES.ID.gt(after))
			.orderBy(SAVED_ROUTES.ID)
			.limit(limit)
			.fetch(SavedRouteStore::view);
	}

	public List<SavedRoute> allAlerts(UUID after, int limit) {
		return db.selectFrom(SAVED_ROUTES)
			.where(DSL.condition(SAVED_ROUTES.ALERTS_ENABLED))
			.and(after == null ? DSL.noCondition() : SAVED_ROUTES.ID.gt(after))
			.orderBy(SAVED_ROUTES.ID)
			.limit(limit)
			.fetch(SavedRouteStore::view);
	}

	private static Condition possible(Instant from, Instant to) {
		LocalDate first = LocalDate.ofInstant(from, TimeConfig.ADDIS_ABABA);
		LocalDate last = LocalDate.ofInstant(to, TimeConfig.ADDIS_ABABA);
		int days = first.datesUntil(last.plusDays(1)).limit(7).mapToInt(SavedRoute::bit).reduce(0, (a, b) -> a | b);
		Condition day = SAVED_ROUTES.DAYS_OF_WEEK.bitAnd((short) days).ne((short) 0);
		// Past midnight every time of day is possible.
		return !first.equals(last) ? day
				: day.and(SAVED_ROUTES.WINDOW_START.le(LocalTime.ofInstant(to, TimeConfig.ADDIS_ABABA)))
					.and(SAVED_ROUTES.WINDOW_END.ge(LocalTime.ofInstant(from, TimeConfig.ADDIS_ABABA)));
	}

	public Set<UUID> keepEnabled(Collection<UUID> ids) {
		return db.select(SAVED_ROUTES.ID)
			.from(SAVED_ROUTES)
			.where(SAVED_ROUTES.ID.in(ids))
			.and(DSL.condition(SAVED_ROUTES.ALERTS_ENABLED))
			.orderBy(SAVED_ROUTES.ID)
			.forKeyShare()
			.fetchSet(SAVED_ROUTES.ID);
	}

	private static SavedRoutesRecord row(SavedRoute route) {
		return new SavedRoutesRecord().setOriginPlaceId(route.originPlaceId())
			.setDestinationPlaceId(route.destinationPlaceId())
			.setDaysOfWeek((short) route.daysOfWeek())
			.setWindowStart(route.windowStart())
			.setWindowEnd(route.windowEnd())
			.setSeats((short) route.seats())
			.setMaxWalkM((short) route.maxWalkMeters())
			.setAlertsEnabled(route.alertsEnabled())
			.setVersion(route.version());
	}

	private static SavedRoute view(SavedRoutesRecord row) {
		return new SavedRoute(row.getId(), row.getUserId(), row.getOriginPlaceId(), row.getDestinationPlaceId(),
				row.getDaysOfWeek(), row.getWindowStart(), row.getWindowEnd(), row.getSeats(), row.getMaxWalkM(),
				row.getAlertsEnabled(), row.getCreatedAt(), row.getVersion());
	}

}
