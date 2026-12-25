package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;

import com.condoride.api.driver.application.DriverEvents.DriverStatusChanged;
import com.condoride.api.platform.events.ProcessedEvents;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.ScheduleStore;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * A driver who may not drive any more: their rides that have not started are cancelled and their schedules paused.
 * Publishing holds the driver's lock and checks the status, so no ride can appear after the suspension. The event may
 * arrive late, after a reinstatement: rides published since then stay.
 */
@Component
class DriverSuspensionListener {

	private final ProcessedEvents processed;

	private final RideStore rides;

	private final ScheduleStore schedules;

	private final RideHistory history;

	private final Clock clock;

	DriverSuspensionListener(ProcessedEvents processed, RideStore rides, ScheduleStore schedules, RideHistory history,
			Clock clock) {
		this.processed = processed;
		this.rides = rides;
		this.schedules = schedules;
		this.history = history;
		this.clock = clock;
	}

	@ApplicationModuleListener
	void on(DriverStatusChanged event) {
		if (!event.endsDriving() || !processed.markProcessed("ride.driver-status", event.eventId())) {
			return;
		}
		Instant now = clock.instant();
		String reason = "DRIVER_" + event.newStatus();
		for (RidesRecord ride : rides.lockNotStarted(event.driverId(), event.at())) {
			history.cancel(ride, reason, reason, null, now);
		}
		schedules.pauseAll(event.driverId(), now);
	}

}
