package com.condoride.api.admin.application;

import java.util.UUID;

/**
 * One audit-log row. {@code before} and {@code after} are serialised to JSON as given: pass views that leave out
 * secrets, OTPs, tokens, full phone numbers and ID or payout account numbers.
 */
public record AuditEntry(String actorType, UUID actorId, String actorRole, String action, String targetType,
		String targetId, Object before, Object after, String reason) {

	public AuditEntry {
		if (action == null || action.isBlank()) {
			throw new IllegalArgumentException("action is required");
		}
		if (("SYSTEM".equals(actorType)) != (actorId == null)) {
			throw new IllegalArgumentException("only SYSTEM entries have no actor");
		}
	}

	public static AuditEntry staff(UUID staffId, String action, String targetType, String targetId) {
		return new AuditEntry("STAFF", staffId, null, action, targetType, targetId, null, null, null);
	}

	public static AuditEntry system(String action, String targetType, String targetId) {
		return new AuditEntry("SYSTEM", null, null, action, targetType, targetId, null, null, null);
	}

	public AuditEntry role(String role) {
		return new AuditEntry(actorType, actorId, role, action, targetType, targetId, before, after, reason);
	}

	public AuditEntry before(Object value) {
		return new AuditEntry(actorType, actorId, actorRole, action, targetType, targetId, value, after, reason);
	}

	public AuditEntry after(Object value) {
		return new AuditEntry(actorType, actorId, actorRole, action, targetType, targetId, before, value, reason);
	}

	public AuditEntry reason(String value) {
		return new AuditEntry(actorType, actorId, actorRole, action, targetType, targetId, before, after, value);
	}

}
