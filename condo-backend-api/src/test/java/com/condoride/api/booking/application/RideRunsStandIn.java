package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.condoride.api.platform.id.Ids;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import com.condoride.api.ride.application.RideEvents.RideNotOperated;
import com.condoride.api.ride.application.RideEvents.RideStopPassed;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideStatus;
import org.jooq.DSLContext;
import org.jooq.Record;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Instead of the ride module's {@link RideRuns}, for tests that import it and need a vehicle they can place. The real
 * one runs in {@link WholeRideTests}. Status, arrivals and departures are really written to the database, so
 * races are real; where the vehicle is and when it arrives is what the test says ({@link #at}).
 */
@Primary
class RideRunsStandIn implements RideRuns {

	static final Duration GRACE = Duration.ofMinutes(3);

	private static final Duration BETWEEN_STOPS = Duration.ofMinutes(10);

	private final DSLContext db;

	private final ApplicationEventPublisher events;

	private final Map<UUID, Vehicle> vehicles = new ConcurrentHashMap<>();

	RideRunsStandIn(DSLContext db, ApplicationEventPublisher events) {
		this.db = db;
		this.events = events;
	}

	/** @param next the first stop that is ahead, reached at {@code eta}; the others follow every 10 minutes */
	private record Vehicle(int next, Instant eta, boolean stale) {
	}

	// ------------------------------------------------------------------------------------------------ for tests

	/** The vehicle reaches stop {@code next} in this time. Stops before it are passed by position only. */
	void at(UUID rideId, int next, Duration away) {
		vehicles.put(rideId, new Vehicle(next, Instant.now().plus(away), false));
	}

	/** Nothing was heard of the vehicle for a while. */
	void silent(UUID rideId) {
		vehicles.computeIfPresent(rideId, (id, vehicle) -> new Vehicle(vehicle.next(), vehicle.eta(), true));
	}

	void ready(UUID rideId) {
		db.execute("UPDATE ride.rides SET status = 'READY_TO_DEPART' WHERE id = ?", rideId);
	}

	/** Under way, with the first stop behind it. */
	void start(UUID rideId) {
		db.execute("UPDATE ride.rides SET status = 'IN_PROGRESS', started_at = now() WHERE id = ?", rideId);
		db.execute("UPDATE ride.ride_stops SET arrived_at = coalesce(arrived_at, now()), departed_at = now() "
				+ "WHERE ride_id = ? AND seq = 0", rideId);
	}

	/** As the ride module does it: the status under the ride's lock, with the event. */
	@Transactional
	public void notOperated(UUID rideId, UUID driverId, String reasonCode) {
		db.execute("UPDATE ride.rides SET status = 'NOT_OPERATED' WHERE id = ?", rideId);
		events.publishEvent(new RideNotOperated(Ids.newId(), rideId, driverId, RideStatus.PUBLISHED, reasonCode,
				Instant.now()));
	}

	/** {@link #departed} as the ride module calls it when the position says so. */
	@Transactional
	public void pass(UUID rideId, int stopSeq) {
		db.execute("SELECT 1 FROM ride.rides WHERE id = ? FOR UPDATE", rideId);
		departed(rideId, stopSeq, Instant.now());
	}

	// ------------------------------------------------------------------------------------------------ RideRuns

	@Override
	public Map<UUID, Progress> progress(Collection<UUID> rideIds) {
		Map<UUID, Progress> all = new HashMap<>();
		for (UUID rideId : rideIds) {
			Record ride = db.fetchOne("SELECT status, started_at FROM ride.rides WHERE id = ? "
					+ "AND status IN ('READY_TO_DEPART', 'IN_PROGRESS')", rideId);
			if (ride != null) {
				all.put(rideId, progress(rideId, RideStatus.valueOf(ride.get(0, String.class)),
						ride.get(1, Instant.class)));
			}
		}
		return all;
	}

	private Progress progress(UUID rideId, RideStatus status, Instant startedAt) {
		Vehicle vehicle = vehicles.get(rideId);
		List<StopProgress> stops = db.fetch("SELECT seq, place_id, arrived_at, departed_at, planned_departure_at "
				+ "FROM ride.ride_stops WHERE ride_id = ? ORDER BY seq", rideId).map(row -> {
			int seq = row.get(0, Integer.class);
			Instant arrivedAt = row.get(2, Instant.class);
			Instant departedAt = row.get(3, Instant.class);
			Instant planned = row.get(4, Instant.class);
			boolean passed = departedAt != null || vehicle != null && seq < vehicle.next();
			Instant eta = passed || arrivedAt != null ? null
					: vehicle == null ? planned
							: vehicle.eta().plus(BETWEEN_STOPS.multipliedBy(seq - vehicle.next()));
			Instant waitsUntil = arrivedAt == null ? null
					: (arrivedAt.isBefore(planned) ? planned : arrivedAt).plus(GRACE);
			return new StopProgress(seq, row.get(1, UUID.class), passed, arrivedAt, departedAt, eta, vehicle == null,
					waitsUntil);
		});
		return new Progress(rideId, status, startedAt,
				vehicle == null ? null : new Position(9.01, 38.7, null, Instant.now(), 0, vehicle.stale()), stops);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void arrived(UUID rideId, int stopSeq, Instant at) {
		db.execute("UPDATE ride.ride_stops SET arrived_at = ?::timestamptz WHERE ride_id = ? AND seq = ? "
				+ "AND arrived_at IS NULL AND departed_at IS NULL", at.toString(), rideId, stopSeq);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void departed(UUID rideId, int stopSeq, Instant at) {
		db.fetch("UPDATE ride.ride_stops SET departed_at = ?::timestamptz WHERE ride_id = ? AND seq <= ? "
				+ "AND departed_at IS NULL RETURNING seq", at.toString(), rideId, stopSeq)
			.forEach(row -> events.publishEvent(new RideStopPassed(Ids.newId(), rideId, row.get(0, Integer.class), at)));
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void complete(UUID rideId, UUID driverId, Instant at) {
		int changed = db.execute("UPDATE ride.rides SET status = 'COMPLETED', completed_at = ?::timestamptz "
				+ "WHERE id = ? AND status = 'IN_PROGRESS'", at.toString(), rideId);
		if (changed != 1) {
			throw new IllegalStateException("ride " + rideId + " is not in progress");
		}
		events.publishEvent(new RideCompleted(Ids.newId(), rideId, driverId, at));
	}

}
