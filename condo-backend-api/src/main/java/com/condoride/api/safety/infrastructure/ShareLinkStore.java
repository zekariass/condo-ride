package com.condoride.api.safety.infrastructure;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.safety.tables.records.TripShareLinksRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.safety.Tables.TRIP_SHARE_LINKS;

@Repository
public class ShareLinkStore {

	private final DSLContext db;

	ShareLinkStore(DSLContext db) {
		this.db = db;
	}

	/** Until the transaction ends, no other transaction can hold this booking's lock. */
	public void lockBooking(UUID bookingId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "safety.share-links:" + bookingId);
	}

	public void insert(TripShareLinksRecord link) {
		db.insertInto(TRIP_SHARE_LINKS).set(link).execute();
	}

	public Optional<TripShareLinksRecord> active(String tokenHash, Instant now) {
		return db.selectFrom(TRIP_SHARE_LINKS)
			.where(TRIP_SHARE_LINKS.TOKEN_HASH.eq(tokenHash))
			.and(works(now))
			.fetchOptional();
	}

	/** Those the passenger made; the ones sent with a call for help are not among them. */
	public int countActive(UUID bookingId, Instant now) {
		return db.fetchCount(TRIP_SHARE_LINKS, ofBooking(bookingId).and(works(now)));
	}

	public void revoke(UUID bookingId, Instant now) {
		db.update(TRIP_SHARE_LINKS)
			.set(TRIP_SHARE_LINKS.REVOKED_AT, now)
			.where(ofBooking(bookingId))
			.and(TRIP_SHARE_LINKS.REVOKED_AT.isNull())
			.execute();
	}

	public void revokeOfIncident(UUID incidentId, Instant now) {
		db.update(TRIP_SHARE_LINKS)
			.set(TRIP_SHARE_LINKS.REVOKED_AT, now)
			.where(TRIP_SHARE_LINKS.INCIDENT_ID.eq(incidentId))
			.and(TRIP_SHARE_LINKS.REVOKED_AT.isNull())
			.execute();
	}

	/** Also revoked ones: they keep their expiry. */
	public int purgeExpiredBefore(Instant instant) {
		return db.deleteFrom(TRIP_SHARE_LINKS).where(TRIP_SHARE_LINKS.EXPIRES_AT.lt(instant)).execute();
	}

	private static Condition ofBooking(UUID bookingId) {
		return TRIP_SHARE_LINKS.BOOKING_ID.eq(bookingId).and(TRIP_SHARE_LINKS.INCIDENT_ID.isNull());
	}

	private static Condition works(Instant now) {
		return TRIP_SHARE_LINKS.REVOKED_AT.isNull().and(TRIP_SHARE_LINKS.EXPIRES_AT.gt(now));
	}

}
