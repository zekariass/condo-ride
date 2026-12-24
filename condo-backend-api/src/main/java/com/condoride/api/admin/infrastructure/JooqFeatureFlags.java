package com.condoride.api.admin.infrastructure;

import java.util.Map;
import java.util.TreeMap;

import com.condoride.api.admin.application.FeatureFlags;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.admin.Tables.FEATURE_FLAGS;

/** Feature flags read straight from PostgreSQL; the table is tiny and flag changes must apply immediately. */
@Repository
class JooqFeatureFlags implements FeatureFlags {

	private final DSLContext db;

	JooqFeatureFlags(DSLContext db) {
		this.db = db;
	}

	@Override
	public boolean isEnabled(String key) {
		Boolean enabled = db.select(FEATURE_FLAGS.ENABLED).from(FEATURE_FLAGS).where(FEATURE_FLAGS.KEY.eq(key))
			.fetchOne(FEATURE_FLAGS.ENABLED);
		return Boolean.TRUE.equals(enabled);
	}

	@Override
	public Map<String, Boolean> clientVisible() {
		Map<String, Boolean> flags = new TreeMap<>();
		db.select(FEATURE_FLAGS.KEY, FEATURE_FLAGS.ENABLED)
			.from(FEATURE_FLAGS)
			.where(FEATURE_FLAGS.CLIENT_VISIBLE.isTrue())
			.forEach(row -> flags.put(row.value1(), row.value2()));
		return flags;
	}

}
