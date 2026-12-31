package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.jooq.ride.tables.records.RideSegmentsRecord;
import com.condoride.jooq.ride.tables.records.RideServiceLocationsRecord;
import com.condoride.jooq.ride.tables.records.RideStatusHistoryRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.RIDES;
import static com.condoride.jooq.ride.Tables.RIDE_SEGMENTS;
import static com.condoride.jooq.ride.Tables.RIDE_SERVICE_LOCATIONS;
import static com.condoride.jooq.ride.Tables.RIDE_STATUS_HISTORY;
import static com.condoride.jooq.ride.Tables.RIDE_STOPS;

/** Rides with their stops, service locations, segments and history. */
@Repository
public class RideStore {

	private final DSLContext db;

	RideStore(DSLContext db) {
		this.db = db;
	}

	public void insert(RidesRecord ride, List<RideServiceLocationsRecord> locations, List<RideStopsRecord> stops,
			List<RideSegmentsRecord> segments) {
		db.insertInto(RIDES).set(ride).execute();
		db.batchInsert(locations).execute();
		db.batchInsert(stops).execute();
		db.batchInsert(segments).execute();
	}

	public void insertHistory(RideStatusHistoryRecord entry) {
		db.insertInto(RIDE_STATUS_HISTORY).set(entry).execute();
	}

	public Optional<RidesRecord> find(UUID id) {
		return db.selectFrom(RIDES).where(RIDES.ID.eq(id)).fetchOptional();
	}

	public List<RidesRecord> findAll(Collection<UUID> ids) {
		return db.selectFrom(RIDES).where(RIDES.ID.in(ids)).fetch();
	}

	public Optional<RidesRecord> lock(UUID id) {
		return db.selectFrom(RIDES).where(RIDES.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** The driver's rides that were created up to {@code createdUntil} and have not started, locked in id order. */
	public List<RidesRecord> lockNotStarted(UUID driverId, Instant createdUntil) {
		return db.selectFrom(RIDES)
			.where(RIDES.DRIVER_ID.eq(driverId))
			.and(RIDES.STATUS.in(names(RideStatus.NOT_STARTED)))
			.and(RIDES.CREATED_AT.le(createdUntil))
			.orderBy(RIDES.ID)
			.forUpdate()
			.fetch();
	}

	/**
	 * An active ride of the driver or of the vehicle that departs before {@code to} and arrives after {@code from}; one
	 * of the driver's own rides if there are several.
	 */
	public Optional<RidesRecord> findOverlapping(UUID driverId, UUID vehicleId, Instant from, Instant to) {
		return db.selectFrom(RIDES)
			.where(RIDES.DRIVER_ID.eq(driverId).or(RIDES.VEHICLE_ID.eq(vehicleId)))
			.and(RIDES.STATUS.in(names(RideStatus.ACTIVE)))
			.and(RIDES.DEPARTURE_AT.lt(to))
			.and(RIDES.ARRIVAL_AT.gt(from))
			.orderBy(DSL.field(RIDES.DRIVER_ID.eq(driverId)).desc(), RIDES.DEPARTURE_AT)
			.limit(1)
			.fetchOptional();
	}

	/**
	 * Upcoming: ready or under way, or published and not past its planned arrival; soonest first. Past: everything else, newest
	 * first.
	 *
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<RidesRecord> page(UUID driverId, boolean upcoming, Instant now, Position after, int limit) {
		Condition open = RIDES.STATUS.in(RideStatus.READY_TO_DEPART.name(), RideStatus.IN_PROGRESS.name())
			.or(RIDES.STATUS.eq(RideStatus.PUBLISHED.name()).and(RIDES.ARRIVAL_AT.ge(now)));
		Condition condition = RIDES.DRIVER_ID.eq(driverId).and(upcoming ? open : DSL.not(open));
		if (after != null) {
			var position = DSL.row(RIDES.DEPARTURE_AT, RIDES.ID);
			condition = condition.and(upcoming ? position.gt(after.departureAt(), after.id())
					: position.lt(after.departureAt(), after.id()));
		}
		return db.selectFrom(RIDES)
			.where(condition)
			.orderBy(upcoming ? List.of(RIDES.DEPARTURE_AT.asc(), RIDES.ID.asc())
					: List.of(RIDES.DEPARTURE_AT.desc(), RIDES.ID.desc()))
			.limit(limit)
			.fetch();
	}

	public void cancel(UUID id, String reason, Instant now) {
		db.update(RIDES)
			.set(RIDES.STATUS, RideStatus.CANCELLED.name())
			.set(RIDES.CANCEL_REASON, reason)
			.set(RIDES.CANCELLED_AT, now)
			.set(RIDES.VERSION, RIDES.VERSION.plus(1))
			.where(RIDES.ID.eq(id))
			.execute();
	}

	public void ready(UUID id, Instant now) {
		db.update(RIDES)
			.set(RIDES.STATUS, RideStatus.READY_TO_DEPART.name())
			.set(RIDES.READY_AT, now)
			.set(RIDES.VERSION, RIDES.VERSION.plus(1))
			.where(RIDES.ID.eq(id))
			.execute();
	}

	public void start(UUID id, Instant at) {
		db.update(RIDES)
			.set(RIDES.STATUS, RideStatus.IN_PROGRESS.name())
			.set(RIDES.READY_AT, DSL.coalesce(RIDES.READY_AT, DSL.val(at, RIDES.READY_AT)))
			.set(RIDES.STARTED_AT, at)
			.setNull(RIDES.LATE_WARNED_AT)
			.set(RIDES.VERSION, RIDES.VERSION.plus(1))
			.where(RIDES.ID.eq(id))
			.execute();
	}

	public void complete(UUID id, Instant at) {
		db.update(RIDES)
			.set(RIDES.STATUS, RideStatus.COMPLETED.name())
			.set(RIDES.COMPLETED_AT, at)
			.set(RIDES.VERSION, RIDES.VERSION.plus(1))
			.where(RIDES.ID.eq(id))
			.execute();
	}

	public void notOperated(UUID id, String reasonCode) {
		db.update(RIDES)
			.set(RIDES.STATUS, RideStatus.NOT_OPERATED.name())
			.set(RIDES.CANCEL_REASON, reasonCode)
			.set(RIDES.VERSION, RIDES.VERSION.plus(1))
			.where(RIDES.ID.eq(id))
			.execute();
	}

	public void operateAnyway(UUID id, Instant now) {
		db.update(RIDES)
			.set(RIDES.OPERATE_ANYWAY_AT, now)
			.set(RIDES.VERSION, RIDES.VERSION.plus(1))
			.where(RIDES.ID.eq(id))
			.execute();
	}

	public void conditionMet(UUID id, Instant now) {
		db.update(RIDES).set(RIDES.CONDITION_MET_AT, now).where(RIDES.ID.eq(id)).execute();
	}

	public void warnedLate(UUID id, Instant now) {
		db.update(RIDES).set(RIDES.LATE_WARNED_AT, now).where(RIDES.ID.eq(id)).execute();
	}

	/** @return {@code false} when the vehicle has already been there or has left */
	public boolean arrive(UUID rideId, int seq, Instant at) {
		return db.update(RIDE_STOPS)
			.set(RIDE_STOPS.ARRIVED_AT, at)
			.where(RIDE_STOPS.RIDE_ID.eq(rideId))
			.and(RIDE_STOPS.SEQ.eq((short) seq))
			.and(RIDE_STOPS.ARRIVED_AT.isNull())
			.and(RIDE_STOPS.DEPARTED_AT.isNull())
			.execute() == 1;
	}

	/**
	 * The stop and every one before it. A stop without an arrival was reached at the latest when it was left; without
	 * that, passengers missing there could never be marked as such.
	 *
	 * @return the stops that had not been left before, in order
	 */
	public List<Integer> depart(UUID rideId, int seq, Instant at) {
		return db.update(RIDE_STOPS)
			.set(RIDE_STOPS.DEPARTED_AT, at)
			.set(RIDE_STOPS.ARRIVED_AT, DSL.coalesce(RIDE_STOPS.ARRIVED_AT, DSL.val(at, RIDE_STOPS.ARRIVED_AT)))
			.where(RIDE_STOPS.RIDE_ID.eq(rideId))
			.and(RIDE_STOPS.SEQ.le((short) seq))
			.and(RIDE_STOPS.DEPARTED_AT.isNull())
			.returning(RIDE_STOPS.SEQ)
			.fetch(row -> row.getSeq().intValue())
			.stream()
			.sorted()
			.toList();
	}

	/** Locks the ride unless somebody else holds it. */
	public Optional<RidesRecord> lockIfFree(UUID id) {
		return db.selectFrom(RIDES).where(RIDES.ID.eq(id)).forUpdate().skipLocked().fetchOptional();
	}

	/** @param plannedArrival counts only those that should have arrived by then */
	public int countInProgress(Instant plannedArrival) {
		return db.fetchCount(RIDES,
				RIDES.STATUS.eq(RideStatus.IN_PROGRESS.name()).and(RIDES.ARRIVAL_AT.le(plannedArrival)));
	}

	public int countInProgress() {
		return db.fetchCount(RIDES, RIDES.STATUS.eq(RideStatus.IN_PROGRESS.name()));
	}

	/** Rides the transitions job has to look at, soonest departure first; it decides again with each one locked. */
	public List<UUID> dueForTransition(Instant readyUntil, Instant decidedUntil, Instant notStartedSince,
			Instant overdueSince, int limit) {
		Condition ready = RIDES.STATUS.eq(RideStatus.PUBLISHED.name()).and(RIDES.DEPARTURE_AT.le(readyUntil));
		Condition undecided = RIDES.CONDITIONAL_DEADLINE_AT.le(decidedUntil)
			.and(RIDES.OPERATE_ANYWAY_AT.isNull())
			.and(RIDES.CONDITION_MET_AT.isNull());
		Condition overdue = RIDES.STATUS.eq(RideStatus.IN_PROGRESS.name())
			.and(RIDES.ARRIVAL_AT.le(overdueSince))
			.and(RIDES.LATE_WARNED_AT.isNull());
		return db.select(RIDES.ID)
			.from(RIDES)
			.where(RIDES.STATUS.in(names(RideStatus.NOT_STARTED))
				.and(ready.or(undecided).or(RIDES.DEPARTURE_AT.le(notStartedSince)))
				.or(overdue))
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.limit(limit)
			.fetch(RIDES.ID);
	}

	/**
	 * For operations, latest departure first.
	 *
	 * @param status {@code null} for any, {@code routeVersionIds}, {@code from} (included) and {@code to} (excluded)
	 * likewise
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<RidesRecord> search(RideStatus status, Collection<UUID> routeVersionIds, Instant from, Instant to,
			Position after, int limit) {
		Condition condition = status == null ? DSL.noCondition() : RIDES.STATUS.eq(status.name());
		if (routeVersionIds != null) {
			condition = condition.and(RIDES.ROUTE_VERSION_ID.in(routeVersionIds));
		}
		if (from != null) {
			condition = condition.and(RIDES.DEPARTURE_AT.ge(from));
		}
		if (to != null) {
			condition = condition.and(RIDES.DEPARTURE_AT.lt(to));
		}
		if (after != null) {
			condition = condition.and(DSL.row(RIDES.DEPARTURE_AT, RIDES.ID).lt(after.departureAt(), after.id()));
		}
		return db.selectFrom(RIDES)
			.where(condition)
			.orderBy(RIDES.DEPARTURE_AT.desc(), RIDES.ID.desc())
			.limit(limit)
			.fetch();
	}

	/**
	 * Drivers with a ride that departs between the two and has not started, in the order of their ids.
	 *
	 * @param after the last one of the previous page, or {@code null}
	 */
	public List<UUID> driversBetween(Instant from, Instant to, UUID after, int limit) {
		return db.selectDistinct(RIDES.DRIVER_ID)
			.from(RIDES)
			.where(notStartedBetween(from, to))
			.and(after == null ? DSL.noCondition() : RIDES.DRIVER_ID.gt(after))
			.orderBy(RIDES.DRIVER_ID)
			.limit(limit)
			.fetch(RIDES.DRIVER_ID);
	}

	/** Soonest first. */
	public List<RidesRecord> notStartedBetween(UUID driverId, Instant from, Instant to) {
		return db.selectFrom(RIDES)
			.where(notStartedBetween(from, to))
			.and(RIDES.DRIVER_ID.eq(driverId))
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.fetch();
	}

	private static Condition notStartedBetween(Instant from, Instant to) {
		return RIDES.STATUS.in(names(RideStatus.NOT_STARTED))
			.and(RIDES.DEPARTURE_AT.ge(from))
			.and(RIDES.DEPARTURE_AT.lt(to));
	}

	/** READY_TO_DEPART and IN_PROGRESS, soonest departure first. */
	public List<RidesRecord> running(int limit) {
		return db.selectFrom(RIDES)
			.where(RIDES.STATUS.in(RideStatus.READY_TO_DEPART.name(), RideStatus.IN_PROGRESS.name()))
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.limit(limit)
			.fetch();
	}

	/** Days from {@code from} on that have a ride of the schedule, whatever became of it. */
	public Set<LocalDate> occurrences(UUID scheduleId, LocalDate from) {
		return db.select(RIDES.OCCURRENCE_DATE)
			.from(RIDES)
			.where(RIDES.SCHEDULE_ID.eq(scheduleId))
			.and(RIDES.OCCURRENCE_DATE.ge(from))
			.fetchSet(RIDES.OCCURRENCE_DATE);
	}

	public boolean hasOccurrence(UUID scheduleId, LocalDate date) {
		return db.fetchExists(RIDES, RIDES.SCHEDULE_ID.eq(scheduleId).and(RIDES.OCCURRENCE_DATE.eq(date)));
	}

	/** Rides of these schedules that have not departed by {@code now}, soonest first, by schedule id. */
	public Map<UUID, List<RidesRecord>> nextOfSchedules(Collection<UUID> scheduleIds, Instant now) {
		return db.selectFrom(RIDES)
			.where(RIDES.SCHEDULE_ID.in(scheduleIds))
			.and(RIDES.DEPARTURE_AT.gt(now))
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.fetchGroups(RIDES.SCHEDULE_ID, RidesRecord.class);
	}

	public Map<UUID, List<RideStopsRecord>> stops(Collection<UUID> rideIds) {
		return db.selectFrom(RIDE_STOPS)
			.where(RIDE_STOPS.RIDE_ID.in(rideIds))
			.orderBy(RIDE_STOPS.RIDE_ID, RIDE_STOPS.SEQ)
			.fetchGroups(RIDE_STOPS.RIDE_ID, RideStopsRecord.class);
	}

	/** In the order of the ids. @param after the last id of the previous page, or {@code null} */
	public List<UUID> completedSince(Instant since, UUID after, int limit) {
		return db.select(RIDES.ID)
			.from(RIDES)
			.where(RIDES.STATUS.eq(RideStatus.COMPLETED.name()))
			.and(RIDES.COMPLETED_AT.ge(since))
			.and(after == null ? DSL.noCondition() : RIDES.ID.gt(after))
			.orderBy(RIDES.ID)
			.limit(limit)
			.fetch(RIDES.ID);
	}

	public Map<UUID, List<RideServiceLocationsRecord>> serviceLocations(Collection<UUID> rideIds) {
		return db.selectFrom(RIDE_SERVICE_LOCATIONS)
			.where(RIDE_SERVICE_LOCATIONS.RIDE_ID.in(rideIds))
			.fetchGroups(RIDE_SERVICE_LOCATIONS.RIDE_ID, RideServiceLocationsRecord.class);
	}

	public Map<UUID, List<RideSegmentsRecord>> segments(Collection<UUID> rideIds) {
		return db.selectFrom(RIDE_SEGMENTS)
			.where(RIDE_SEGMENTS.RIDE_ID.in(rideIds))
			.orderBy(RIDE_SEGMENTS.RIDE_ID, RIDE_SEGMENTS.SEQ)
			.fetchGroups(RIDE_SEGMENTS.RIDE_ID, RideSegmentsRecord.class);
	}

	/** Locks the segments one after the other in ascending seq, so overlapping reservations cannot deadlock. */
	public List<RideSegmentsRecord> lockSegments(UUID rideId, int firstSeq, int lastSeq) {
		return db.selectFrom(RIDE_SEGMENTS)
			.where(RIDE_SEGMENTS.RIDE_ID.eq(rideId))
			.and(RIDE_SEGMENTS.SEQ.between((short) firstSeq, (short) lastSeq))
			.orderBy(RIDE_SEGMENTS.SEQ)
			.forUpdate()
			.fetch();
	}

	/** @param seats negative to give seats back; the segments must be locked */
	public void addReserved(UUID rideId, int firstSeq, int lastSeq, int seats) {
		db.update(RIDE_SEGMENTS)
			.set(RIDE_SEGMENTS.SEATS_RESERVED, RIDE_SEGMENTS.SEATS_RESERVED.plus((short) seats))
			.set(RIDE_SEGMENTS.VERSION, RIDE_SEGMENTS.VERSION.plus(1))
			.where(RIDE_SEGMENTS.RIDE_ID.eq(rideId))
			.and(RIDE_SEGMENTS.SEQ.between((short) firstSeq, (short) lastSeq))
			.execute();
	}

	private static List<String> names(Collection<RideStatus> statuses) {
		return statuses.stream().map(Enum::name).toList();
	}

	/** A place in a list of rides. */
	public record Position(Instant departureAt, UUID id) {

		public String cursor() {
			return Cursors.encode(departureAt.toString(), id.toString());
		}

		/** @return {@code null} for the first page */
		public static Position of(String cursor) {
			if (cursor == null || cursor.isBlank()) {
				return null;
			}
			List<String> parts = Cursors.decode(cursor, 2);
			try {
				return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
			}
			catch (DateTimeParseException | IllegalArgumentException ex) {
				throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
			}
		}

	}

}
