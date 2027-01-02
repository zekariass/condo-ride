package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Recurring schedules and the rides they have published, for passengers who repeat a seat on one. Nothing here locks. */
public interface RideSchedules {

	Optional<Schedule> find(UUID scheduleId);

	/** By schedule id; unknown ids are left out. */
	Map<UUID, Schedule> findAll(Collection<UUID> scheduleIds);

	/** By ride id; rides published by hand are left out. */
	Map<UUID, Occurrence> occurrences(Collection<UUID> rideIds);

	/** Rides of the schedule planned to leave after this moment, whatever became of them, soonest first. */
	List<Occurrence> leavingAfter(UUID scheduleId, Instant after);

	Optional<Occurrence> on(UUID scheduleId, LocalDate day);

	/**
	 * @param daysOfWeek bit 0 = Monday … bit 6 = Sunday
	 * @param departureTime in Addis Ababa; rides published before the driver changed it keep their own
	 * @param validUntil last day, inclusive, or {@code null}
	 * @param cashAllowed by the driver and, at present, by the platform
	 */
	record Schedule(UUID id, UUID driverId, UUID vehicleId, UUID routeVersionId, int daysOfWeek, LocalTime departureTime,
			LocalDate validUntil, boolean cashAllowed, RideTypes.ScheduleStatus status) {
	}

	/** @param day the calendar day in Addis Ababa the ride was published for */
	record Occurrence(UUID rideId, UUID scheduleId, LocalDate day) {
	}

}
