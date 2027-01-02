package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.infrastructure.RepeatStore;
import com.condoride.api.ride.application.RideSchedules;
import com.condoride.api.ride.application.RideSchedules.Occurrence;
import com.condoride.api.ride.application.RideSchedules.Schedule;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** From a ride to the repeating booking it belongs to. */
@Component
class RepeatedRides implements RepeatableRides {

	private final RideSchedules schedules;

	private final RepeatStore repeats;

	RepeatedRides(RideSchedules schedules, RepeatStore repeats) {
		this.schedules = schedules;
		this.repeats = repeats;
	}

	@Override
	public Set<UUID> repeatable(UUID passengerId, Collection<UUID> rideIds) {
		Map<UUID, Occurrence> occurrences = schedules.occurrences(rideIds);
		if (occurrences.isEmpty()) {
			return Set.of();
		}
		Map<UUID, Schedule> known = schedules
			.findAll(occurrences.values().stream().map(Occurrence::scheduleId).collect(Collectors.toSet()));
		Set<UUID> repeated = repeats.schedulesRepeated(passengerId, known.keySet());
		return occurrences.values().stream().filter(occurrence -> {
			Schedule schedule = known.get(occurrence.scheduleId());
			return schedule.status() == ScheduleStatus.ACTIVE && schedule.cashAllowed() && !schedule.driverId().equals(passengerId)
					&& !repeated.contains(schedule.id());
		}).map(Occurrence::rideId).collect(Collectors.toSet());
	}

	/**
	 * The passenger has cancelled a booking on this ride: their repeating booking leaves that day out from now on. The
	 * caller holds the passenger's lock.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	void leaveOut(UUID passengerId, UUID rideId, Instant now) {
		Occurrence occurrence = schedules.occurrences(Set.of(rideId)).get(rideId);
		if (occurrence != null) {
			repeats.open(passengerId, occurrence.scheduleId())
				.filter(repeat -> RepeatRules.covers(repeat, occurrence.day()))
				.ifPresent(repeat -> repeats.skip(repeat.getId(), occurrence.day(), now));
		}
	}

}
