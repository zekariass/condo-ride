package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;

/**
 * Whether to tell a passenger to leave for the pickup (technical design §16).
 *
 * <p>A vehicle that runs early moves the reminder forward, but nobody can have missed it by that: whether it is too
 * late, or was too late when the passenger booked, counts from the later of plan and estimate.
 *
 * @param pickupAt what to tell the passenger
 * @param usefulUntil the later of plan and estimate
 */
record LeaveTime(Instant pickupAt, Instant usefulUntil, Decision decision) {

	enum Decision {

		/** Not yet; it may still move. */
		WAIT,

		SEND,

		/** Of no use any more. */
		SKIP

	}

	/**
	 * @param plannedAt when the passenger was told to be there
	 * @param expectedAt the estimate or the arrival, or the plan again while there is neither
	 * @param lead the walk and the buffer
	 */
	static LeaveTime of(Instant plannedAt, Instant expectedAt, Duration lead, Duration latest, Instant confirmedAt,
			Instant now) {
		Instant later = expectedAt.isBefore(plannedAt) ? plannedAt : expectedAt;
		// A vehicle that is there already waits until the time the passenger was told.
		Instant pickupAt = expectedAt.isAfter(now) ? expectedAt : later;
		if (now.isBefore(expectedAt.minus(lead))) {
			return new LeaveTime(pickupAt, later, Decision.WAIT);
		}
		Instant due = later.minus(lead);
		boolean useless = !now.isBefore(later) || now.isAfter(due.plus(latest)) || confirmedAt.isAfter(due);
		return new LeaveTime(pickupAt, later, useless ? Decision.SKIP : Decision.SEND);
	}

}
