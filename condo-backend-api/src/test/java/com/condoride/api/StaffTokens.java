package com.condoride.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.security.AccessTokens;
import org.jooq.DSLContext;

/**
 * The one place integration tests mint staff tokens for {@code /admin/v1}. It inserts the
 * {@code identity.staff_users} row and GLOBAL role assignments (compliance checks and route versions reference it) and returns the token.
 * It also opens an {@code identity.staff_sessions} row, because {@code /admin/v1} rejects a token whose {@code sid}
 * has no open session.
 */
public final class StaffTokens {

	private final DSLContext db;

	private final AccessTokens tokens;

	public StaffTokens(DSLContext db, AccessTokens tokens) {
		this.db = db;
		this.tokens = tokens;
	}

	/** A new ACTIVE staff member with these roles, and a token for them. */
	public Staff staff(String... roles) {
		UUID staffId = UUID.randomUUID();
		db.execute("INSERT INTO identity.staff_users (id, email, full_name, password_hash, status) "
				+ "VALUES (?, ?, 'Test Staff', 'x', 'ACTIVE')", staffId, "staff-" + staffId + "@test.condoride.et");
		for (String role : roles) {
			db.execute("INSERT INTO identity.staff_role_assignments (staff_id, role) VALUES (?, ?)", staffId, role);
		}
		UUID sessionId = UUID.randomUUID();
		db.execute("INSERT INTO identity.staff_sessions (id, staff_id, expires_at) VALUES (?, ?, now() + interval '8 hours')",
				sessionId, staffId);
		return new Staff(staffId, tokens.issueForStaff(staffId, sessionId, List.of(roles)).value());
	}

	/** The {@code Authorization} header value for a new staff member with these roles. */
	public String staffToken(String... roles) {
		return staff(roles).bearer();
	}

	/** @param token the raw access token */
	public record Staff(UUID id, String token) {

		public String bearer() {
			return "Bearer " + token;
		}

	}

}
