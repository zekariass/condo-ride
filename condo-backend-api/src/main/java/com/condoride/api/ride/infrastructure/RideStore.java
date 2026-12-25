package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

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
	 * Upcoming: under way, or published and not past its planned arrival; soonest first. Past: everything else, newest
	 * first.
	 *
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<RidesRecord> page(UUID driverId, boolean upcoming, Instant now, Position after, int limit) {
		Condition open = RIDES.STATUS.eq(RideStatus.IN_PROGRESS.name())
			.or(RIDES.STATUS.in(names(RideStatus.NOT_STARTED)).and(RIDES.ARRIVAL_AT.ge(now)));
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

	/** A place in a driver's list. */
	public record Position(Instant departureAt, UUID id) {
	}

}
