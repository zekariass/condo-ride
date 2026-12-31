package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;

import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.api.ride.application.RideStatus;

/**
 * Whether to tell a passenger that the vehicle is about to come, or is there (technical design §16).
 *
 * @param at when the vehicle gets to the passenger; {@code null} while that cannot be told
 */
record ArrivalTime(Decision decision, Instant at) {

	enum Decision {

		/** Not yet, or nobody knows where the vehicle is. */
		WAIT,

		ARRIVING,

		/** At the stop. */
		HERE,

		/** Of no use any more. */
		SKIP

	}

	/**
	 * @param pickupAt what the passenger was told
	 * @param earlier how long before the stop the vehicle comes to the passenger: zero, or the way to a block
	 * @param within how long before the arrival to tell
	 * @param confirmedAt somebody who got the seat with the vehicle this close has just been told
	 */
	static ArrivalTime of(Progress run, int pickupSeq, Instant pickupAt, Duration earlier, Duration within,
			Instant confirmedAt, Instant now) {
		StopProgress stop = Approach.stop(run, pickupSeq).orElseThrow();
		if (stop.passed()) {
			return new ArrivalTime(Decision.SKIP, null);
		}
		if (stop.arrivedAt() != null) {
			return new ArrivalTime(confirmedAt.isAfter(stop.arrivedAt().minus(within)) ? Decision.SKIP : Decision.HERE,
					stop.arrivedAt());
		}
		boolean started = run.status() == RideStatus.IN_PROGRESS;
		if (stop.eta() == null || run.position() == null || run.position().stale()
				|| stop.approximate() && !started) {
			return new ArrivalTime(Decision.WAIT, null);
		}
		Instant at = stop.eta().minus(earlier);
		if (!started && at.isBefore(pickupAt)) {
			// Many drivers live next to the first stop: until they start, being near does not mean that they come.
			at = pickupAt;
		}
		Instant due = at.minus(within);
		if (now.isBefore(due)) {
			return new ArrivalTime(Decision.WAIT, at);
		}
		return new ArrivalTime(confirmedAt.isAfter(due) ? Decision.SKIP : Decision.ARRIVING, at);
	}

}
