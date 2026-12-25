package com.condoride.api.geo.application;

import java.util.UUID;

import com.condoride.api.admin.application.AuditEntry;

/**
 * Who makes an admin change, for the audit trail: a staff member (the staff JWT subject) or the system (dev seed).
 *
 * @param staffId {@code null} for the system
 * @param role the staff role the change was authorised with, if known
 */
public record Actor(UUID staffId, String role) {

	public static Actor staff(UUID staffId, String role) {
		if (staffId == null) {
			throw new IllegalArgumentException("staffId is required");
		}
		return new Actor(staffId, role);
	}

	public static Actor system() {
		return new Actor(null, null);
	}

	AuditEntry entry(String action, String targetType, UUID targetId) {
		AuditEntry entry = staffId == null ? AuditEntry.system(action, targetType, targetId.toString())
				: AuditEntry.staff(staffId, action, targetType, targetId.toString());
		return role == null ? entry : entry.role(role);
	}

}
