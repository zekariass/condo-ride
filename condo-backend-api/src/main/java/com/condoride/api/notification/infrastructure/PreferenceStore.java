package com.condoride.api.notification.infrastructure;

import java.util.Map;
import java.util.UUID;

import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.notification.Tables.PREFERENCES;

@Repository
public class PreferenceStore {

	private final DSLContext db;

	PreferenceStore(DSLContext db) {
		this.db = db;
	}

	/** By category; only what the user has chosen. */
	public Map<String, Boolean> of(UUID userId) {
		return db.select(PREFERENCES.CATEGORY, PREFERENCES.ENABLED)
			.from(PREFERENCES)
			.where(PREFERENCES.USER_ID.eq(userId))
			.fetchMap(PREFERENCES.CATEGORY, PREFERENCES.ENABLED);
	}

	public void save(UUID userId, String category, boolean enabled) {
		db.insertInto(PREFERENCES)
			.set(PREFERENCES.USER_ID, userId)
			.set(PREFERENCES.CATEGORY, category)
			.set(PREFERENCES.ENABLED, enabled)
			.onConflict(PREFERENCES.USER_ID, PREFERENCES.CATEGORY)
			.doUpdate()
			.set(PREFERENCES.ENABLED, enabled)
			.execute();
	}

	public void deleteOf(UUID userId) {
		db.deleteFrom(PREFERENCES).where(PREFERENCES.USER_ID.eq(userId)).execute();
	}

}
