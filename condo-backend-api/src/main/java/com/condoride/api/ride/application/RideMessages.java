package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.UUID;

/** What the ride topics carry (API specification §3.12). */
final class RideMessages {

	private RideMessages() {
	}

	record LocationMessage(double lat, double lng, Integer headingDeg, Instant recordedAt) {
	}

	/** @param stopSeq the stop that was reached or passed, or {@code null} when the status changed */
	record StatusMessage(UUID rideId, RideStatus status, Integer stopSeq, Instant at) {
	}

}
