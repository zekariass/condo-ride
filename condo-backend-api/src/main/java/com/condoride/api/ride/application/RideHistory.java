package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.realtime.Realtime;
import com.condoride.api.platform.realtime.Realtime.RideChannel;
import com.condoride.api.platform.web.CorrelationId;
import com.condoride.api.ride.application.RideEvents.RideCancelled;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import com.condoride.api.ride.application.RideEvents.RideNotOperated;
import com.condoride.api.ride.application.RideEvents.RidePublished;
import com.condoride.api.ride.application.RideEvents.RideReadyToDepart;
import com.condoride.api.ride.application.RideEvents.RideStarted;
import com.condoride.api.ride.application.RideMessages.StatusMessage;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.RunStore;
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

	private final RunStore runs;

	private final Realtime realtime;

	private final ApplicationEventPublisher events;

	RideHistory(RideStore rides, RunStore runs, Realtime realtime, ApplicationEventPublisher events) {
		this.rides = rides;
		this.runs = runs;
		this.realtime = realtime;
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
		runs.forgetPosition(locked.getId());
		record(locked.getId(), from, RideStatus.CANCELLED, reason, driverId, now);
		events.publishEvent(
				new RideCancelled(Ids.newId(), locked.getId(), locked.getDriverId(), from, reasonCode, now));
	}

	/** @param driverId {@code null} when the system does it shortly before the departure */
	@Transactional(propagation = Propagation.MANDATORY)
	void ready(RidesRecord locked, UUID driverId, Instant now) {
		require(locked, RideStatus.PUBLISHED);
		rides.ready(locked.getId(), now);
		record(locked.getId(), RideStatus.PUBLISHED, RideStatus.READY_TO_DEPART, null, driverId, now);
		events.publishEvent(new RideReadyToDepart(Ids.newId(), locked.getId(), locked.getDriverId(), now));
	}

	/** @param at when the vehicle left, by the driver's phone */
	@Transactional(propagation = Propagation.MANDATORY)
	void started(RidesRecord locked, Instant at) {
		RideStatus from = RideStatus.valueOf(locked.getStatus());
		require(locked, RideStatus.PUBLISHED, RideStatus.READY_TO_DEPART);
		rides.start(locked.getId(), at);
		record(locked.getId(), from, RideStatus.IN_PROGRESS, null, locked.getDriverId(), at);
		events.publishEvent(new RideStarted(Ids.newId(), locked.getId(), locked.getDriverId(),
				locked.getRouteVersionId(), locked.getEnRouteBookingEnabled(), at));
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void completed(RidesRecord locked, Instant at) {
		require(locked, RideStatus.IN_PROGRESS);
		rides.complete(locked.getId(), at);
		runs.forgetPosition(locked.getId());
		record(locked.getId(), RideStatus.IN_PROGRESS, RideStatus.COMPLETED, null, locked.getDriverId(), at);
		events.publishEvent(new RideCompleted(Ids.newId(), locked.getId(), locked.getDriverId(), at));
	}

	/** @param reasonCode MINIMUM_NOT_REACHED or NOT_STARTED */
	@Transactional(propagation = Propagation.MANDATORY)
	void notOperated(RidesRecord locked, String reasonCode, Instant now) {
		RideStatus from = RideStatus.valueOf(locked.getStatus());
		require(locked, RideStatus.PUBLISHED, RideStatus.READY_TO_DEPART);
		rides.notOperated(locked.getId(), reasonCode);
		runs.forgetPosition(locked.getId());
		record(locked.getId(), from, RideStatus.NOT_OPERATED, reasonCode, null, now);
		events.publishEvent(
				new RideNotOperated(Ids.newId(), locked.getId(), locked.getDriverId(), from, reasonCode, now));
	}

	private static void require(RidesRecord locked, RideStatus... expected) {
		if (!List.of(expected).contains(RideStatus.valueOf(locked.getStatus()))) {
			throw new IllegalStateException("not possible for a ride that is " + locked.getStatus());
		}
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
		if (from != null) {
			realtime.toRide(rideId, RideChannel.STATUS, new StatusMessage(rideId, to, null, now));
		}
	}

}
