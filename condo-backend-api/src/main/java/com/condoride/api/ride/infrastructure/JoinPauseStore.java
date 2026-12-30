package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.Set;
import java.util.UUID;

import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.DRIVER_JOIN_PAUSES;

/** Drivers who take no requests to join on the way; a row is a driver who is offline. */
@Repository
public class JoinPauseStore {

	private final DSLContext db;

	JoinPauseStore(DSLContext db) {
		this.db = db;
	}

	public boolean paused(UUID driverId) {
		return db.fetchExists(DRIVER_JOIN_PAUSES, DRIVER_JOIN_PAUSES.DRIVER_ID.eq(driverId));
	}

	public Set<UUID> paused(Collection<UUID> driverIds) {
		return driverIds.isEmpty() ? Set.of()
				: db.select(DRIVER_JOIN_PAUSES.DRIVER_ID)
					.from(DRIVER_JOIN_PAUSES)
					.where(DRIVER_JOIN_PAUSES.DRIVER_ID.in(driverIds))
					.fetchSet(DRIVER_JOIN_PAUSES.DRIVER_ID);
	}

	/** Paused before, it keeps the time of the first. */
	public void pause(UUID driverId, Instant now) {
		db.insertInto(DRIVER_JOIN_PAUSES)
			.set(DRIVER_JOIN_PAUSES.DRIVER_ID, driverId)
			.set(DRIVER_JOIN_PAUSES.PAUSED_AT, now)
			.onConflictDoNothing()
			.execute();
	}

	public void resume(UUID driverId) {
		db.deleteFrom(DRIVER_JOIN_PAUSES).where(DRIVER_JOIN_PAUSES.DRIVER_ID.eq(driverId)).execute();
	}

}
