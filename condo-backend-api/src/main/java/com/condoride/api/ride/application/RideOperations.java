package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideViews.DriverRide;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** The driver's steps from an open boarding to the departure (technical design §8.1). Somebody else's ride is {@code NOT_FOUND}. */
@Service
public class RideOperations {

	private final RideStore rides;

	private final RideHistory history;

	private final RunningRides running;

	private final RidePassengers passengers;

	private final PublishEligibility eligibility;

	private final PublishRules rules;

	private final DriverRideViews views;

	private final RideRunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	RideOperations(RideStore rides, RideHistory history, RunningRides running, RidePassengers passengers,
			PublishEligibility eligibility, PublishRules rules, DriverRideViews views, RideRunProperties run,
			TransactionTemplate tx, Clock clock) {
		this.rides = rides;
		this.history = history;
		this.running = running;
		this.passengers = passengers;
		this.eligibility = eligibility;
		this.rules = rules;
		this.views = views;
		this.run = run;
		this.tx = tx;
		this.clock = clock;
	}

	/** Opens boarding. Repeating it, or doing it after the system has, returns the ride as it is. */
	public DriverRide ready(UUID driverId, UUID rideId) {
		return tx.execute(status -> {
			RidesRecord ride = lockOwn(driverId, rideId);
			RideStatus current = RideStatus.valueOf(ride.getStatus());
			Instant now = now();
			if (current != RideStatus.READY_TO_DEPART) {
				if (current != RideStatus.PUBLISHED) {
					throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notPublished");
				}
				if (!run.mayGetReady(current, ride.getDepartureAt(), now)) {
					throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.readyTooEarly",
							run.readyBefore().toMinutes());
				}
				history.ready(ride, driverId, now);
			}
			return view(rideId);
		});
	}

	/**
	 * The vehicle leaves its first pickup stop.
	 *
	 * @param deviceRecordedAt when the driver pressed the button; ignored when it cannot be right
	 */
	public DriverRide start(UUID driverId, UUID rideId, Instant deviceRecordedAt) {
		return tx.execute(status -> {
			RidesRecord ride = lockOwn(driverId, rideId);
			RideStatus current = RideStatus.valueOf(ride.getStatus());
			Instant now = now();
			if (!RideStatus.NOT_STARTED.contains(current)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notStartable");
			}
			if (!run.mayStart(current, ride.getDepartureAt(), now)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.startTooEarly",
						run.startBefore().toMinutes());
			}
			rules.requireEligible(eligibility.check(driverId, ride.getVehicleId(),
					PublishRules.addisDay(ride.getDepartureAt())));
			int first = running.firstPickup(rideId);
			List<UUID> open = passengers.notResolvedAt(rideId, first);
			if (!open.isEmpty()) {
				throw new ApiException(ErrorCode.BOOKINGS_UNRESOLVED, null, null, Map.of("bookingIds", open));
			}
			Instant at = startedAt(ride, deviceRecordedAt, now);
			history.started(ride, at);
			running.departed(rideId, first, at);
			return view(rideId);
		});
	}

	/** The minimum of a conditional departure no longer counts. Only before the decision. */
	public DriverRide operateAnyway(UUID driverId, UUID rideId) {
		return tx.execute(status -> {
			RidesRecord ride = lockOwn(driverId, rideId);
			if (DepartureCommitment.valueOf(ride.getDepartureCommitment()) != DepartureCommitment.CONDITIONAL) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notConditional");
			}
			if (!RideStatus.NOT_STARTED.contains(RideStatus.valueOf(ride.getStatus()))) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notStartable");
			}
			if (ride.getOperateAnywayAt() == null) {
				Instant now = now();
				if (!now.isBefore(ride.getConditionalDeadlineAt())) {
					throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.decisionMade");
				}
				rides.operateAnyway(rideId, now);
			}
			return view(rideId);
		});
	}

	/** The phone's time when the ride could already start then, after boarding opened, and it is not in the future. */
	private Instant startedAt(RidesRecord ride, Instant device, Instant now) {
		if (device == null || device.isAfter(now) || device.isBefore(ride.getDepartureAt().minus(run.startBefore()))
				|| ride.getReadyAt() != null && device.isBefore(ride.getReadyAt())) {
			return now;
		}
		return device.truncatedTo(ChronoUnit.MICROS);
	}

	private RidesRecord lockOwn(UUID driverId, UUID rideId) {
		return rides.lock(rideId)
			.filter(row -> row.getDriverId().equals(driverId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private DriverRide view(UUID rideId) {
		return views.ride(rides.find(rideId).orElseThrow());
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
