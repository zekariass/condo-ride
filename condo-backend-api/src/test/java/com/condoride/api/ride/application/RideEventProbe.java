package com.condoride.api.ride.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.condoride.api.ride.application.RideEvents.RideCancelled;
import com.condoride.api.ride.application.RideEvents.RidePublished;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Receives the ride module's events through the outbox, like a real consumer. */
@Component
class RideEventProbe {

	private final List<RidePublished> published = new CopyOnWriteArrayList<>();

	private final List<RideCancelled> cancelled = new CopyOnWriteArrayList<>();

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
