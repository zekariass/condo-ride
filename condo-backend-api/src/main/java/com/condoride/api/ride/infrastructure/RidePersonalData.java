package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Name;
import com.condoride.api.platform.privacy.DataCopy.Weekdays;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.OpenBusiness;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.RECURRING_SCHEDULES;
import static com.condoride.jooq.ride.Tables.RIDES;

/** Rides stay: they are the passengers' records too. Where the vehicle was is deleted after 90 days for everybody. */
@Repository
class RidePersonalData implements PersonalData {

	private final DSLContext db;

	private final ScheduleStore schedules;

	private final RouteCatalog routes;

	private final JoinPauseStore pauses;

	RidePersonalData(DSLContext db, ScheduleStore schedules, RouteCatalog routes, JoinPauseStore pauses) {
		this.db = db;
		this.schedules = schedules;
		this.routes = routes;
		this.pauses = pauses;
	}

	@Override
	public Set<OpenBusiness> openBusiness(UUID userId) {
		return db.fetchExists(RIDES,
				RIDES.DRIVER_ID.eq(userId).and(RIDES.STATUS.in(RideStatus.ACTIVE.stream().map(Enum::name).toList())))
						? Set.of(OpenBusiness.PLANNED_RIDES) : Set.of();
	}

	@Override
	public void closing(UUID userId, Instant now) {
		schedules.pauseAll(userId, now);
	}

	@Override
	public void erase(UUID userId, Instant now) {
		pauses.resume(userId);
		db.update(RECURRING_SCHEDULES)
			.set(RECURRING_SCHEDULES.STATUS, ScheduleStatus.ENDED.name())
			.set(RECURRING_SCHEDULES.UPDATED_AT, now)
			.set(RECURRING_SCHEDULES.VERSION, RECURRING_SCHEDULES.VERSION.plus(1))
			.where(RECURRING_SCHEDULES.DRIVER_ID.eq(userId))
			.and(RECURRING_SCHEDULES.STATUS.ne(ScheduleStatus.ENDED.name()))
			.execute();
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		List<RidesRecord> rides = db.selectFrom(RIDES)
			.where(RIDES.DRIVER_ID.eq(userId))
			.orderBy(RIDES.DEPARTURE_AT.desc(), RIDES.ID.desc())
			.fetch();
		List<RecurringSchedulesRecord> repeating = schedules.ofDriver(userId);
		Map<UUID, RouteVersion> versions = routes.findAll(Stream
			.concat(rides.stream().map(RidesRecord::getRouteVersionId),
					repeating.stream().map(RecurringSchedulesRecord::getRouteVersionId))
			.collect(Collectors.toSet()));

		var rideRows = copy.table(Chapter.RIDES, "departure", "route", "seats", "status", "note");
		rides.forEach(ride -> rideRows.row(ride.getDepartureAt(), name(versions, ride.getRouteVersionId()),
				ride.getSeatsTotal(), new Word(ride.getStatus()),
				// What the driver wrote, or a code of ours.
				new Word(ride.getCancelReason())));

		var scheduleRows = copy.table(Chapter.SCHEDULES, "days", "time", "route", "seats", "status", "since", "until");
		repeating.forEach(schedule -> scheduleRows.row(new Weekdays(schedule.getDaysOfWeek()),
				schedule.getDepartureLocalTime(), name(versions, schedule.getRouteVersionId()), schedule.getSeatsOffered(),
				new Word(schedule.getStatus()), schedule.getValidFrom(), schedule.getValidUntil()));
	}

	private static Name name(Map<UUID, RouteVersion> versions, UUID id) {
		RouteVersion version = versions.get(id);
		return version == null ? null : new Name(version.route().nameEn(), version.route().nameAm());
	}

}
