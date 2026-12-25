package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.platform.events.ProcessedEvents;
import com.condoride.api.ride.application.RideEvents.RideStopPassed;
import com.condoride.api.ride.application.Rides;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * The vehicle has passed a pickup: whoever still waits for an answer or a payment there cannot get on any more, so the
 * seats come back at once and not only at the deadline (technical design §8.3).
 *
 * <p>No request can be missed. A stop is marked as passed with the ride locked, and asking to join checks that mark
 * under the same lock: a request is either refused, or committed before the mark and found here.
 */
@Component
class StopPassedListener {

	private final ProcessedEvents processed;

	private final Rides rides;

	private final BookingStore bookings;

	private final BookingTransitions transitions;

	private final Clock clock;

	StopPassedListener(ProcessedEvents processed, Rides rides, BookingStore bookings, BookingTransitions transitions,
			Clock clock) {
		this.processed = processed;
		this.rides = rides;
		this.bookings = bookings;
		this.transitions = transitions;
		this.clock = clock;
	}

	@ApplicationModuleListener
	void on(RideStopPassed event) {
		if (!processed.markProcessed("booking.ride-stop-passed", event.eventId())) {
			return;
		}
		rides.lock(event.rideId());
		Instant now = clock.instant();
		bookings.onRide(event.rideId(), BookingStatus.UNCONFIRMED)
			.stream()
			.filter(booking -> booking.getPickupSeq() <= event.stopSeq())
			.forEach(booking -> transitions.expire(booking, "PICKUP_PASSED", now));
	}

}
