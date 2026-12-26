package com.condoride.api;

import java.util.Map;
import java.util.UUID;

import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import org.jooq.DSLContext;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Changes rules as a platform administrator does. All tests share one database, so whoever changes a rule calls
 * {@link #forget} afterwards.
 */
public final class RuleChanges {

	private final MockMvc mvc;

	private final DSLContext db;

	private final Staff admin;

	public RuleChanges(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.mvc = mvc;
		this.db = db;
		this.admin = new StaffTokens(db, tokens).staff("PLATFORM_ADMIN");
	}

	public UUID adminId() {
		return admin.id();
	}

	/** @param version the one that counts now */
	public void change(String key, int version, Map<String, Integer> values) throws Exception {
		mvc.perform(put("/admin/v1/rules/" + key).header(HttpHeaders.AUTHORIZATION, admin.bearer())
			.contentType(MediaType.APPLICATION_JSON)
			.content(JsonMapper.shared()
				.writeValueAsString(Map.of("version", version, "values", values, "reason", "for a test"))))
			.andExpect(status().isOk());
	}

	/** The usual values count again. Nothing but a test can do this: the table refuses it. */
	public static void forget(DSLContext db) {
		db.transaction(tx -> {
			tx.dsl().execute("ALTER TABLE admin.policy_settings DISABLE TRIGGER policy_settings_immutable");
			tx.dsl().execute("DELETE FROM admin.policy_settings");
			tx.dsl().execute("ALTER TABLE admin.policy_settings ENABLE TRIGGER policy_settings_immutable");
		});
	}

}
