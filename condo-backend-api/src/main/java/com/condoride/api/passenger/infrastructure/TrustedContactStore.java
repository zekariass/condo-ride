package com.condoride.api.passenger.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.passenger.application.TrustedContact;
import com.condoride.jooq.passenger.tables.records.TrustedContactsRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.passenger.Tables.TRUSTED_CONTACTS;

@Repository
public class TrustedContactStore {

	private final DSLContext db;

	TrustedContactStore(DSLContext db) {
		this.db = db;
	}

	/** Until the transaction ends, no other transaction can hold this user's lock. */
	public void lockUser(UUID userId) {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", "passenger.trusted-contacts:" + userId);
	}

	public List<TrustedContact> list(UUID userId) {
		return db.selectFrom(TRUSTED_CONTACTS)
			.where(TRUSTED_CONTACTS.USER_ID.eq(userId))
			.orderBy(TRUSTED_CONTACTS.CREATED_AT, TRUSTED_CONTACTS.ID)
			.fetch(row -> new TrustedContact(row.getId(), row.getName(), row.getPhoneE164()));
	}

	public void save(UUID userId, TrustedContact contact, Instant now) {
		db.insertInto(TRUSTED_CONTACTS)
			.set(new TrustedContactsRecord().setId(contact.id())
				.setUserId(userId)
				.setName(contact.name())
				.setPhoneE164(contact.phone())
				.setCreatedAt(now))
			.onConflict(TRUSTED_CONTACTS.ID)
			.doUpdate()
			.set(TRUSTED_CONTACTS.NAME, contact.name())
			.execute();
	}

	public void delete(UUID userId, UUID id) {
		db.deleteFrom(TRUSTED_CONTACTS)
			.where(TRUSTED_CONTACTS.ID.eq(id))
			.and(TRUSTED_CONTACTS.USER_ID.eq(userId))
			.execute();
	}

}
