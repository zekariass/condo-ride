package com.condoride.api.demand.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.jooq.demand.tables.records.RouteAlertMatchesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.demand.Tables.ROUTE_ALERT_MATCHES;

/** Rides found for route alerts. */
@Repository
public class RouteAlertMatchStore {

	private static final String PENDING = "PENDING";

	private static final String NOTIFIED = "NOTIFIED";

	private static final String SKIPPED = "SKIPPED";

	/** Inlined, so that the planner can match the partial index. */
	private static final Condition IS_PENDING = ROUTE_ALERT_MATCHES.STATUS.eq(DSL.inline(PENDING));

	private final DSLContext db;

	RouteAlertMatchStore(DSLContext db) {
		this.db = db;
	}

	/**
	 * A ride that is known already changes nothing, unless it was SKIPPED: it suits the alert again, for example because
	 * a seat became free, and has not been announced.
	 *
	 * @param matches PENDING, in the order of the alerts, so that two rounds for a ride cannot deadlock
	 * @return how many are new or open again
	 */
	public int add(List<RouteAlertMatchesRecord> matches) {
		return db.insertInto(ROUTE_ALERT_MATCHES)
			.set(matches)
			.onConflict(ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID, ROUTE_ALERT_MATCHES.RIDE_ID)
			.doUpdate()
			.set(ROUTE_ALERT_MATCHES.STATUS, PENDING)
			.set(ROUTE_ALERT_MATCHES.MATCHED_AT, DSL.excluded(ROUTE_ALERT_MATCHES.MATCHED_AT))
			.set(ROUTE_ALERT_MATCHES.DEPARTURE_AT, DSL.excluded(ROUTE_ALERT_MATCHES.DEPARTURE_AT))
			.set(ROUTE_ALERT_MATCHES.PICKUP_PLACE_ID, DSL.excluded(ROUTE_ALERT_MATCHES.PICKUP_PLACE_ID))
			.set(ROUTE_ALERT_MATCHES.DROPOFF_PLACE_ID, DSL.excluded(ROUTE_ALERT_MATCHES.DROPOFF_PLACE_ID))
			.where(ROUTE_ALERT_MATCHES.STATUS.eq(SKIPPED))
			.execute();
	}

	/** Alerts with a match that waits since {@code before} or longer, in the order of their ids. */
	public List<UUID> alertsDue(Instant before, UUID after, int limit) {
		return db.selectDistinct(ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID)
			.from(ROUTE_ALERT_MATCHES)
			.where(IS_PENDING)
			.and(ROUTE_ALERT_MATCHES.MATCHED_AT.le(before))
			.and(after == null ? DSL.noCondition() : ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID.gt(after))
			.orderBy(ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID)
			.limit(limit)
			.fetch(ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID);
	}

	/** The rides that wait for a message to any of these alerts. */
	public Set<UUID> pendingRides(Collection<UUID> savedRouteIds) {
		return db.selectDistinct(ROUTE_ALERT_MATCHES.RIDE_ID)
			.from(ROUTE_ALERT_MATCHES)
			.where(ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID.in(savedRouteIds))
			.and(IS_PENDING)
			.fetchSet(ROUTE_ALERT_MATCHES.RIDE_ID);
	}

	/** Waits for a transaction that holds them, and then returns only what that one has left PENDING. */
	public List<RouteAlertMatchesRecord> lockPending(UUID savedRouteId) {
		return db.selectFrom(ROUTE_ALERT_MATCHES)
			.where(ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID.eq(savedRouteId))
			.and(IS_PENDING)
			.orderBy(ROUTE_ALERT_MATCHES.ID)
			.forUpdate()
			.fetch();
	}

	/** The recurring schedules that this alert has had a message about. */
	public Set<UUID> announcedSchedules(UUID savedRouteId) {
		return db.selectDistinct(ROUTE_ALERT_MATCHES.SCHEDULE_ID)
			.from(ROUTE_ALERT_MATCHES)
			.where(ROUTE_ALERT_MATCHES.SAVED_ROUTE_ID.eq(savedRouteId))
			.and(ROUTE_ALERT_MATCHES.SCHEDULE_ID.isNotNull())
			.and(ROUTE_ALERT_MATCHES.STATUS.eq(NOTIFIED))
			.fetchSet(ROUTE_ALERT_MATCHES.SCHEDULE_ID);
	}

	public void notified(Collection<UUID> ids, Instant now) {
		db.update(ROUTE_ALERT_MATCHES)
			.set(ROUTE_ALERT_MATCHES.STATUS, NOTIFIED)
			.set(ROUTE_ALERT_MATCHES.NOTIFIED_AT, now)
			.where(ROUTE_ALERT_MATCHES.ID.in(ids))
			.execute();
	}

	public void skipped(Collection<UUID> ids) {
		db.update(ROUTE_ALERT_MATCHES)
			.set(ROUTE_ALERT_MATCHES.STATUS, SKIPPED)
			.where(ROUTE_ALERT_MATCHES.ID.in(ids))
			.execute();
	}

}
