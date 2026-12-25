package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.ride.application.RidePassengers.Count;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.RunStore;
import com.condoride.jooq.ride.tables.records.RidesRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What happens to a ride by the clock (technical design §8.1, §11.2). It looks for rides without locking and then
 * takes them one by one, each in its own transaction: a ride that somebody holds at that moment is left to the next
 * round, and one that fails does not stop the others.
 */
@Component
class RideTransitions {

	static final int BATCH = 500;

	private static final Logger log = LoggerFactory.getLogger(RideTransitions.class);

	private final RideStore rides;

	private final RunStore runs;

	private final RideHistory history;

	private final RidePassengers passengers;

	private final RideRunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	RideTransitions(RideStore rides, RunStore runs, RideHistory history, RidePassengers passengers,
			RideRunProperties run, TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.history = history;
		this.passengers = passengers;
		this.run = run;
		this.tx = tx;
		this.clock = clock;
	}

	void run() {
		Instant now = clock.instant();
		for (UUID id : rides.dueForTransition(now.plus(run.autoReadyBefore()), now, now.minus(run.notStartedAfter()),
				now.minus(run.overdueAfter()), BATCH)) {
			try {
				tx.executeWithoutResult(status -> rides.lockIfFree(id).ifPresent(this::advance));
			}
			catch (RuntimeException ex) {
				log.error("Could not advance ride {}", id, ex);
			}
		}
	}

	private void advance(RidesRecord ride) {
		Instant now = clock.instant();
		RideStatus status = RideStatus.valueOf(ride.getStatus());
		if (status == RideStatus.IN_PROGRESS) {
			if (ride.getLateWarnedAt() == null && !ride.getArrivalAt().isAfter(now.minus(run.overdueAfter()))) {
				log.warn("Ride {} is still in progress {} hours after its planned arrival", ride.getId(),
						run.overdueAfter().toHours());
				rides.warnedLate(ride.getId(), now);
			}
			return;
		}
		if (!RideStatus.NOT_STARTED.contains(status) || !conditionHolds(ride, now)) {
			return;
		}
		if (!ride.getDepartureAt().isAfter(now.minus(run.notStartedAfter()))) {
			notStarted(ride, now);
		}
		else if (status == RideStatus.PUBLISHED
				&& !ride.getDepartureAt().isAfter(now.plus(run.autoReadyBefore()))) {
			history.ready(ride, null, now);
		}
	}

	/** Decided once, at the deadline: a passenger who cancels later does not stop the ride. */
	private boolean conditionHolds(RidesRecord ride, Instant now) {
		if (ride.getConditionalDeadlineAt() == null || ride.getConditionalDeadlineAt().isAfter(now)
				|| ride.getOperateAnywayAt() != null || ride.getConditionMetAt() != null) {
			return true;
		}
		Count count = passengers.count(ride.getId());
		boolean met = (ride.getMinPassengers() == null || count.passengers() >= ride.getMinPassengers())
				&& (ride.getMinJourneyRevenueMinor() == null
						|| count.revenueMinor() >= ride.getMinJourneyRevenueMinor());
		if (met) {
			rides.conditionMet(ride.getId(), now);
		}
		else {
			history.notOperated(ride, "MINIMUM_NOT_REACHED", now);
		}
		return met;
	}

	/** A driver who is under way but forgot the button must not lose the ride: then only a warning, once. */
	private void notStarted(RidesRecord ride, Instant now) {
		boolean moving = passengers.count(ride.getId()).boarded() > 0
				|| !runs.positions(List.of(ride.getId()), now.minus(run.recentPosition())).isEmpty();
		if (!moving) {
			history.notOperated(ride, "NOT_STARTED", now);
		}
		else if (ride.getLateWarnedAt() == null) {
			log.warn("Ride {} seems to be under way but was never started", ride.getId());
			rides.warnedLate(ride.getId(), now);
		}
	}

}
