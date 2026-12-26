package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.ride.application.RideSchedules.Occurrence;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.jooq.ride.tables.records.RecurringScheduleLocationsRecord;
import com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.RECURRING_SCHEDULES;
import static com.condoride.jooq.ride.Tables.RECURRING_SCHEDULE_LOCATIONS;
import static com.condoride.jooq.ride.Tables.RIDES;

/** Recurring schedules and the locations their driver chose. */
@Repository
public class ScheduleStore {

	private final DSLContext db;

	ScheduleStore(DSLContext db) {
		this.db = db;
	}

	public void insert(RecurringSchedulesRecord schedule, List<RecurringScheduleLocationsRecord> locations) {
		db.insertInto(RECURRING_SCHEDULES).set(schedule).execute();
		if (!locations.isEmpty()) {
			db.batchInsert(locations).execute();
		}
	}

	/** Links two schedules to each other. */
	public void pair(UUID first, UUID second) {
		setPair(first, second);
		setPair(second, first);
	}

	private void setPair(UUID id, UUID pairedWith) {
		db.update(RECURRING_SCHEDULES)
			.set(RECURRING_SCHEDULES.PAIRED_SCHEDULE_ID, pairedWith)
			.where(RECURRING_SCHEDULES.ID.eq(id))
			.execute();
	}

	public Optional<RecurringSchedulesRecord> find(UUID id) {
		return db.selectFrom(RECURRING_SCHEDULES).where(RECURRING_SCHEDULES.ID.eq(id)).fetchOptional();
	}

	public List<RecurringSchedulesRecord> findAll(Collection<UUID> ids) {
		return db.selectFrom(RECURRING_SCHEDULES).where(RECURRING_SCHEDULES.ID.in(ids)).fetch();
	}

	/** Those of these rides that belong to a schedule. */
	public List<Occurrence> occurrences(Collection<UUID> rideIds) {
		return occurrences(RIDES.ID.in(rideIds).and(RIDES.SCHEDULE_ID.isNotNull()));
	}

	public List<Occurrence> leavingAfter(UUID scheduleId, Instant after) {
		return occurrences(RIDES.SCHEDULE_ID.eq(scheduleId).and(RIDES.DEPARTURE_AT.gt(after)));
	}

	public Optional<Occurrence> on(UUID scheduleId, LocalDate day) {
		return occurrences(RIDES.SCHEDULE_ID.eq(scheduleId).and(RIDES.OCCURRENCE_DATE.eq(day))).stream().findFirst();
	}

	private List<Occurrence> occurrences(Condition condition) {
		return db.select(RIDES.ID, RIDES.SCHEDULE_ID, RIDES.OCCURRENCE_DATE)
			.from(RIDES)
			.where(condition)
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.fetch(row -> new Occurrence(row.value1(), row.value2(), row.value3()));
	}

	public Optional<RecurringSchedulesRecord> lock(UUID id) {
		return db.selectFrom(RECURRING_SCHEDULES).where(RECURRING_SCHEDULES.ID.eq(id)).forUpdate().fetchOptional();
	}

	public List<RecurringSchedulesRecord> ofDriver(UUID driverId) {
		return db.selectFrom(RECURRING_SCHEDULES)
			.where(RECURRING_SCHEDULES.DRIVER_ID.eq(driverId))
			.orderBy(RECURRING_SCHEDULES.CREATED_AT, RECURRING_SCHEDULES.ID)
			.fetch();
	}

	public List<UUID> activeIds() {
		return db.select(RECURRING_SCHEDULES.ID)
			.from(RECURRING_SCHEDULES)
			.where(RECURRING_SCHEDULES.STATUS.eq(ScheduleStatus.ACTIVE.name()))
			.orderBy(RECURRING_SCHEDULES.ID)
			.fetch(RECURRING_SCHEDULES.ID);
	}

	/** In no particular order; empty means every location of the route. */
	public List<RecurringScheduleLocationsRecord> locations(UUID scheduleId) {
		return db.selectFrom(RECURRING_SCHEDULE_LOCATIONS)
			.where(RECURRING_SCHEDULE_LOCATIONS.SCHEDULE_ID.eq(scheduleId))
			.fetch();
	}

	/** Writes what a driver may change. */
	public void update(RecurringSchedulesRecord schedule, Instant now) {
		db.update(RECURRING_SCHEDULES)
			.set(RECURRING_SCHEDULES.DAYS_OF_WEEK, schedule.getDaysOfWeek())
			.set(RECURRING_SCHEDULES.DEPARTURE_LOCAL_TIME, schedule.getDepartureLocalTime())
			.set(RECURRING_SCHEDULES.SEATS_OFFERED, schedule.getSeatsOffered())
			.set(RECURRING_SCHEDULES.VALID_UNTIL, schedule.getValidUntil())
			.set(RECURRING_SCHEDULES.STATUS, schedule.getStatus())
			.set(RECURRING_SCHEDULES.UPDATED_AT, now)
			.set(RECURRING_SCHEDULES.VERSION, RECURRING_SCHEDULES.VERSION.plus(1))
			.where(RECURRING_SCHEDULES.ID.eq(schedule.getId()))
			.execute();
	}

	public void setLastSkipReason(UUID id, String reason) {
		db.update(RECURRING_SCHEDULES)
			.set(RECURRING_SCHEDULES.LAST_SKIP_REASON, reason)
			.where(RECURRING_SCHEDULES.ID.eq(id))
			.and(RECURRING_SCHEDULES.LAST_SKIP_REASON.isDistinctFrom(reason))
			.execute();
	}

	/** @return how many were active */
	public int pauseAll(UUID driverId, Instant now) {
		return db.update(RECURRING_SCHEDULES)
			.set(RECURRING_SCHEDULES.STATUS, ScheduleStatus.PAUSED.name())
			.set(RECURRING_SCHEDULES.UPDATED_AT, now)
			.set(RECURRING_SCHEDULES.VERSION, RECURRING_SCHEDULES.VERSION.plus(1))
			.where(RECURRING_SCHEDULES.DRIVER_ID.eq(driverId))
			.and(RECURRING_SCHEDULES.STATUS.eq(ScheduleStatus.ACTIVE.name()))
			.execute();
	}

}
