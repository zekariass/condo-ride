package com.condoride.api.contact.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import com.condoride.jooq.contact.tables.records.MessagesRecord;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.contact.Tables.MESSAGES;
import static com.condoride.jooq.contact.Tables.READS;

@Repository
public class ChatStore {

	private final DSLContext db;

	ChatStore(DSLContext db) {
		this.db = db;
	}

	/** Until the transaction ends, nobody else writes in this chat: whether to announce a message is decided once. */
	public void lock(UUID bookingId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "contact.messages:" + bookingId);
	}

	public MessagesRecord insert(UUID bookingId, UUID rideId, UUID passengerId, UUID driverId, boolean byDriver,
			String text, Instant at) {
		MessagesRecord row = new MessagesRecord().setId(Ids.newId())
			.setBookingId(bookingId)
			.setRideId(rideId)
			.setPassengerId(passengerId)
			.setDriverId(driverId)
			.setByDriver(byDriver)
			.setText(text)
			.setSentAt(at);
		db.insertInto(MESSAGES).set(row).execute();
		return row;
	}

	/** Oldest first; bookings without messages are left out. */
	public Map<UUID, List<MessagesRecord>> of(Collection<UUID> bookingIds) {
		return db.selectFrom(MESSAGES)
			.where(MESSAGES.BOOKING_ID.in(bookingIds))
			.orderBy(MESSAGES.SENT_AT, MESSAGES.ID)
			.fetchGroups(MESSAGES.BOOKING_ID, message -> message);
	}

	/** Bookings with messages on this ride. */
	public List<UUID> bookingsOn(UUID rideId) {
		return db.selectDistinct(MESSAGES.BOOKING_ID)
			.from(MESSAGES)
			.where(MESSAGES.RIDE_ID.eq(rideId))
			.fetch(MESSAGES.BOOKING_ID);
	}

	/** Up to when the driver, or the passenger, has read; bookings where nothing was read are left out. */
	public Map<UUID, Instant> readUntil(Collection<UUID> bookingIds, boolean byDriver) {
		return db.selectFrom(READS)
			.where(READS.BOOKING_ID.in(bookingIds))
			.and(READS.BY_DRIVER.eq(byDriver))
			.fetchMap(READS.BOOKING_ID, READS.READ_AT);
	}

	/** Never back. */
	public void read(UUID bookingId, boolean byDriver, Instant until) {
		db.insertInto(READS, READS.BOOKING_ID, READS.BY_DRIVER, READS.READ_AT)
			.values(bookingId, byDriver, until)
			.onConflict(READS.BOOKING_ID, READS.BY_DRIVER)
			.doUpdate()
			.set(READS.READ_AT, DSL.greatest(READS.READ_AT, DSL.excluded(READS.READ_AT)))
			.execute();
	}

	/** Of trips whose last message is this old, so that a conversation goes as a whole. @return how many messages */
	public int purgeQuietSince(Instant before) {
		var recent = MESSAGES.as("recent");
		int purged = db.deleteFrom(MESSAGES)
			.where(MESSAGES.SENT_AT.lt(before))
			.andNotExists(DSL.selectOne()
				.from(recent)
				.where(recent.BOOKING_ID.eq(MESSAGES.BOOKING_ID))
				.and(recent.SENT_AT.ge(before)))
			.execute();
		db.deleteFrom(READS)
			.where(READS.READ_AT.lt(before))
			.andNotExists(DSL.selectOne().from(MESSAGES).where(MESSAGES.BOOKING_ID.eq(READS.BOOKING_ID)))
			.execute();
		return purged;
	}

}
