package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.api.ride.infrastructure.ScheduleStore;
import com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord;

import org.springframework.stereotype.Service;

@Service
class StoredRideSchedules implements RideSchedules {

	private final ScheduleStore schedules;

	StoredRideSchedules(ScheduleStore schedules) {
		this.schedules = schedules;
	}

	@Override
	public Optional<Schedule> find(UUID scheduleId) {
		return schedules.find(scheduleId).map(StoredRideSchedules::view);
	}

	@Override
	public Map<UUID, Schedule> findAll(Collection<UUID> scheduleIds) {
		return scheduleIds.isEmpty() ? Map.of() : schedules.findAll(scheduleIds)
			.stream()
			.map(StoredRideSchedules::view)
			.collect(Collectors.toMap(Schedule::id, Function.identity()));
	}

	@Override
	public Map<UUID, Occurrence> occurrences(Collection<UUID> rideIds) {
		return rideIds.isEmpty() ? Map.of() : schedules.occurrences(rideIds)
			.stream()
			.collect(Collectors.toMap(Occurrence::rideId, Function.identity()));
	}

	@Override
	public List<Occurrence> leavingAfter(UUID scheduleId, Instant after) {
		return schedules.leavingAfter(scheduleId, after);
	}

	@Override
	public Optional<Occurrence> on(UUID scheduleId, LocalDate day) {
		return schedules.on(scheduleId, day);
	}

	private static Schedule view(RecurringSchedulesRecord row) {
		return new Schedule(row.getId(), row.getDriverId(), row.getVehicleId(), row.getRouteVersionId(),
				row.getDaysOfWeek(), row.getDepartureLocalTime(), row.getValidUntil(),
				ScheduleStatus.valueOf(row.getStatus()));
	}

}
