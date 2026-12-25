package com.condoride.api.ride.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.condoride.api.ride.application.RideEvents.RideCancelled;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import com.condoride.api.ride.application.RideEvents.RideNotOperated;
import com.condoride.api.ride.application.RideEvents.RidePublished;
import com.condoride.api.ride.application.RideEvents.RideReadyToDepart;
import com.condoride.api.ride.application.RideEvents.RideStarted;
import com.condoride.api.ride.application.RideEvents.RideStopPassed;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Receives the ride module's events through the outbox, like a real consumer. */
@Component
class RideEventProbe {

	private final List<RidePublished> published = new CopyOnWriteArrayList<>();

	private final List<RideCancelled> cancelled = new CopyOnWriteArrayList<>();

	private final List<Object> running = new CopyOnWriteArrayList<>();

	/** Every event of this type, of all rides. */
	<T> List<T> running(Class<T> type) {
		return running.stream().filter(type::isInstance).map(type::cast).toList();
	}

	@ApplicationModuleListener
	void on(RideReadyToDepart event) {
		running.add(event);
	}

	@ApplicationModuleListener
	void on(RideStarted event) {
		running.add(event);
	}

	@ApplicationModuleListener
	void on(RideStopPassed event) {
		running.add(event);
	}

	@ApplicationModuleListener
	void on(RideCompleted event) {
		running.add(event);
	}

	@ApplicationModuleListener
	void on(RideNotOperated event) {
		running.add(event);
	}

	List<RidePublished> published(UUID rideId) {
		return published.stream().filter(event -> event.rideId().equals(rideId)).toList();
	}

	List<RideCancelled> cancelled(UUID rideId) {
		return cancelled.stream().filter(event -> event.rideId().equals(rideId)).toList();
	}

	@ApplicationModuleListener
	void on(RidePublished event) {
		published.add(event);
	}

	@ApplicationModuleListener
	void on(RideCancelled event) {
		cancelled.add(event);
	}

}
