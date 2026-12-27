package com.condoride.api.identity.infrastructure;

import java.util.UUID;

import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.PersonalData;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.CONSENTS;
import static com.condoride.jooq.identity.Tables.USERS;
import static com.condoride.jooq.identity.Tables.USER_DEVICES;

/** The account itself. {@code AccountClosures} erases it, after everything else. */
@Repository
class IdentityPersonalData implements PersonalData {

	private final DSLContext db;

	IdentityPersonalData(DSLContext db) {
		this.db = db;
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		db.selectFrom(USERS)
			.where(USERS.ID.eq(userId))
			.forEach(user -> copy.table(Chapter.ACCOUNT, "phone", "firstName", "lastName", "language", "since")
				.row(user.getPhoneE164(), user.getFirstName(), user.getLastName(), new Word(user.getPreferredLanguage()),
						user.getCreatedAt()));

		var consents = copy.table(Chapter.CONSENTS, "consent", "documentVersion", "agreedAt", "withdrawnAt");
		db.selectFrom(CONSENTS)
			.where(CONSENTS.USER_ID.eq(userId))
			.orderBy(CONSENTS.GRANTED_AT, CONSENTS.ID)
			.forEach(consent -> consents.row(new Word(consent.getConsentType()), consent.getDocumentVersion(),
					consent.getGrantedAt(), consent.getWithdrawnAt()));

		var devices = copy.table(Chapter.DEVICES, "device", "appVersion", "lastSeenAt");
		db.selectFrom(USER_DEVICES)
			.where(USER_DEVICES.USER_ID.eq(userId))
			.orderBy(USER_DEVICES.LAST_SEEN_AT.desc(), USER_DEVICES.ID)
			.forEach(device -> devices.row(new Word(device.getPlatform()), device.getAppVersion(), device.getLastSeenAt()));
	}

}
