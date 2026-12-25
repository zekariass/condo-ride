package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.CorrelationId;
import com.condoride.api.ride.application.RideEvents.RideCancelled;
import com.condoride.api.ride.application.RideEvents.RidePublished;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.jooq.ride.tables.records.RideStatusHistoryRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Status changes of rides: each one writes the ride, a history row and an outbox event in the same transaction. */
@Component
class RideHistory {

	private final RideStore rides;

	private final ApplicationEventPublisher events;

	RideHistory(RideStore rides, ApplicationEventPublisher events) {
		this.rides = rides;
		this.events = events;
	}

	/** @param ride just inserted as PUBLISHED */
	@Transactional(propagation = Propagation.MANDATORY)
	void published(RidesRecord ride, Instant now) {
		// A generated ride was published by the system, following the driver's schedule.
		boolean generated = ride.getScheduleId() != null;
		record(ride.getId(), null, RideStatus.PUBLISHED, null, generated ? null : ride.getDriverId(), now);
		events.publishEvent(new RidePublished(Ids.newId(), ride.getId(), ride.getDriverId(), ride.getRouteVersionId(),
				ride.getDepartureAt(), ride.getScheduleId(), now));
	}

	/**
	 * @param locked the ride, locked and not started
	 * @param reason what passengers and the driver see: the driver's words, or {@code reasonCode} for the system
	 * @param driverId {@code null} when the system cancels
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	void cancel(RidesRecord locked, String reason, String reasonCode, UUID driverId, Instant now) {
		RideStatus from = RideStatus.valueOf(locked.getStatus());
		if (!RideStatus.NOT_STARTED.contains(from)) {
			throw new IllegalStateException("a ride that is " + from + " cannot be cancelled");
		}
		rides.cancel(locked.getId(), reason, now);
		record(locked.getId(), from, RideStatus.CANCELLED, reason, driverId, now);
		events.publishEvent(
				new RideCancelled(Ids.newId(), locked.getId(), locked.getDriverId(), from, reasonCode, now));
	}

	private void record(UUID rideId, RideStatus from, RideStatus to, String reason, UUID driverId, Instant now) {
		rides.insertHistory(new RideStatusHistoryRecord().setId(Ids.newId())
			.setRideId(rideId)
			.setFromStatus(from == null ? null : from.name())
			.setToStatus(to.name())
			.setReason(reason)
			.setActorType(driverId == null ? "SYSTEM" : "DRIVER")
			.setActorId(driverId)
			.setCorrelationId(CorrelationId.current())
			.setAt(now));
	}

}
