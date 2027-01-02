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

import com.condoride.api.payment.application.CashPayment;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.api.ride.infrastructure.ScheduleStore;
import com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord;

import org.springframework.stereotype.Service;

@Service
class StoredRideSchedules implements RideSchedules {

	private final ScheduleStore schedules;

	private final CashPayment cashPayment;

	StoredRideSchedules(ScheduleStore schedules, CashPayment cashPayment) {
		this.schedules = schedules;
		this.cashPayment = cashPayment;
	}

	@Override
	public Optional<Schedule> find(UUID scheduleId) {
		return schedules.find(scheduleId).map(row -> view(row, cashPayment.on()));
	}

	@Override
	public Map<UUID, Schedule> findAll(Collection<UUID> scheduleIds) {
		if (scheduleIds.isEmpty()) {
			return Map.of();
		}
		boolean payCash = cashPayment.on();
		return schedules.findAll(scheduleIds)
			.stream()
			.map(row -> view(row, payCash))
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

	private static Schedule view(RecurringSchedulesRecord row, boolean payCash) {
		return new Schedule(row.getId(), row.getDriverId(), row.getVehicleId(), row.getRouteVersionId(),
				row.getDaysOfWeek(), row.getDepartureLocalTime(), row.getValidUntil(),
				payCash && row.getCashAllowed(),
				ScheduleStatus.valueOf(row.getStatus()));
	}

}
