package com.condoride.api.driver.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.domain.DriverStatus;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.driver.Tables.DRIVER_STATUS_HISTORY;

@Repository
public class StatusHistoryStore {

	private final DSLContext db;

	StatusHistoryStore(DSLContext db) {
		this.db = db;
	}

	public void insert(UUID id, UUID driverId, Entry entry) {
		db.insertInto(DRIVER_STATUS_HISTORY)
			.set(DRIVER_STATUS_HISTORY.ID, id)
			.set(DRIVER_STATUS_HISTORY.DRIVER_ID, driverId)
			.set(DRIVER_STATUS_HISTORY.FROM_STATUS, entry.from() == null ? null : entry.from().name())
			.set(DRIVER_STATUS_HISTORY.TO_STATUS, entry.to().name())
			.set(DRIVER_STATUS_HISTORY.REASON, entry.reason())
			.set(DRIVER_STATUS_HISTORY.ACTOR_TYPE, entry.actorType())
			.set(DRIVER_STATUS_HISTORY.ACTOR_ID, entry.actorId())
			.set(DRIVER_STATUS_HISTORY.AT, entry.at())
			.execute();
	}

	/** Oldest first. */
	public List<Entry> of(UUID driverId) {
		return db.selectFrom(DRIVER_STATUS_HISTORY)
			.where(DRIVER_STATUS_HISTORY.DRIVER_ID.eq(driverId))
			.orderBy(DRIVER_STATUS_HISTORY.AT, DRIVER_STATUS_HISTORY.ID)
			.fetch(row -> new Entry(row.getFromStatus() == null ? null : DriverStatus.valueOf(row.getFromStatus()),
					DriverStatus.valueOf(row.getToStatus()), row.getReason(), row.getActorType(), row.getActorId(),
					row.getAt()));
	}

	/** @param from {@code null} for the application itself */
	public record Entry(DriverStatus from, DriverStatus to, String reason, String actorType, UUID actorId, Instant at) {
	}

}
