package com.condoride.api.booking.infrastructure;

import java.util.UUID;

import com.condoride.jooq.booking.tables.records.DriverRideEventsRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.booking.Tables.DRIVER_RIDE_EVENTS;

/** What drivers' phones reported, with the answer each event got. */
@Repository
public class DriverEventStore {

	private final DSLContext db;

	DriverEventStore(DSLContext db) {
		this.db = db;
	}

	/**
	 * Takes the event's id. Waits when another transaction is just using the same id.
	 *
	 * @return {@code false} when the id was used before
	 */
	public boolean claim(DriverRideEventsRecord event) {
		return db.insertInto(DRIVER_RIDE_EVENTS).set(event).onConflictDoNothing().execute() == 1;
	}

	public DriverRideEventsRecord get(UUID eventId) {
		return db.selectFrom(DRIVER_RIDE_EVENTS).where(DRIVER_RIDE_EVENTS.EVENT_ID.eq(eventId)).fetchSingle();
	}

	/** @param code {@code null} when it was applied */
	public void answer(UUID eventId, String code, String flag) {
		db.update(DRIVER_RIDE_EVENTS)
			.set(DRIVER_RIDE_EVENTS.RESULT, code == null ? "APPLIED" : "REJECTED")
			.set(DRIVER_RIDE_EVENTS.CODE, code)
			.set(DRIVER_RIDE_EVENTS.FLAG, flag)
			.where(DRIVER_RIDE_EVENTS.EVENT_ID.eq(eventId))
			.execute();
	}

	public int rejected(UUID bookingId, String code) {
		return db.fetchCount(DRIVER_RIDE_EVENTS,
				DRIVER_RIDE_EVENTS.BOOKING_ID.eq(bookingId).and(DRIVER_RIDE_EVENTS.CODE.eq(code)));
	}

}
