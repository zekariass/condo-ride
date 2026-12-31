package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.platform.id.Ids;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.CONSENTS;

@Repository
public class ConsentStore {

	private final DSLContext db;

	ConsentStore(DSLContext db) {
		this.db = db;
	}

	/** Records a grant unless the same document version is already granted and not withdrawn. */
	public void grant(UUID userId, String type, String documentVersion, Instant now) {
		if (!agreed(userId, type, documentVersion)) {
			db.insertInto(CONSENTS)
				.set(CONSENTS.ID, Ids.newId())
				.set(CONSENTS.USER_ID, userId)
				.set(CONSENTS.CONSENT_TYPE, type)
				.set(CONSENTS.DOCUMENT_VERSION, documentVersion)
				.set(CONSENTS.GRANTED_AT, now)
				.execute();
		}
	}

	/** Agreed to exactly this version of the document. */
	public boolean agreed(UUID userId, String type, String documentVersion) {
		return db.fetchExists(CONSENTS, CONSENTS.USER_ID.eq(userId)
			.and(CONSENTS.CONSENT_TYPE.eq(type))
			.and(CONSENTS.DOCUMENT_VERSION.eq(documentVersion))
			.and(CONSENTS.WITHDRAWN_AT.isNull()));
	}

	public void withdraw(UUID userId, String type, Instant now) {
		db.update(CONSENTS)
			.set(CONSENTS.WITHDRAWN_AT, now)
			.where(CONSENTS.USER_ID.eq(userId).and(CONSENTS.CONSENT_TYPE.eq(type)).and(CONSENTS.WITHDRAWN_AT.isNull()))
			.execute();
	}

}
