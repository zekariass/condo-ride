package com.condoride.api.admin.infrastructure;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.condoride.jooq.admin.tables.records.PolicySettingsRecord;
import org.jooq.DSLContext;
import org.jooq.JSONB;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.admin.Tables.POLICY_SETTINGS;

/** Changed rules. Rows are only added. */
@Repository
public class PolicyStore {

	private static final TypeReference<Map<String, Integer>> VALUES = new TypeReference<>() {
	};

	private final DSLContext db;

	private final JsonMapper json;

	PolicyStore(DSLContext db, JsonMapper json) {
		this.db = db;
		this.json = json;
	}

	public Optional<PolicySettingsRecord> newest(String key) {
		return versions(key, 1).stream().findFirst();
	}

	/** By key, only of rules that were changed. */
	public Map<String, PolicySettingsRecord> newest() {
		return db.select(POLICY_SETTINGS.fields())
			.distinctOn(POLICY_SETTINGS.KEY)
			.from(POLICY_SETTINGS)
			.orderBy(POLICY_SETTINGS.KEY, POLICY_SETTINGS.VERSION.desc())
			.fetchInto(POLICY_SETTINGS)
			.intoMap(POLICY_SETTINGS.KEY);
	}

	public List<PolicySettingsRecord> versions(String key, int limit) {
		return db.selectFrom(POLICY_SETTINGS)
			.where(POLICY_SETTINGS.KEY.eq(key))
			.orderBy(POLICY_SETTINGS.VERSION.desc())
			.limit(limit)
			.fetch();
	}

	/** @return {@code false} when somebody else has just stored this version */
	public boolean insert(PolicySettingsRecord row) {
		return db.insertInto(POLICY_SETTINGS)
			.set(row)
			.onConflict(POLICY_SETTINGS.KEY, POLICY_SETTINGS.VERSION)
			.doNothing()
			.execute() == 1;
	}

	public Map<String, Integer> values(PolicySettingsRecord row) {
		return json.readValue(row.getValue().data(), VALUES);
	}

	public JSONB toJson(Map<String, Integer> values) {
		return JSONB.valueOf(json.writeValueAsString(values));
	}

}
