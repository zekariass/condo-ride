package com.condoride.api.pricing.application;

import java.util.UUID;

import com.condoride.api.admin.application.AuditEntry;

/**
 * Who changes a pricing rule, for separation of duties and the audit trail.
 *
 * @param staffId {@code null} for the system (local seed)
 * @param role the staff role that authorised the call
 */
public record Actor(UUID staffId, String role) {

	public static Actor officer(UUID staffId) {
		return staff(staffId, "FINANCE_OFFICER");
	}

	public static Actor approver(UUID staffId) {
		return staff(staffId, "FINANCE_APPROVER");
	}

	public static Actor system() {
		return new Actor(null, null);
	}

	private static Actor staff(UUID staffId, String role) {
		if (staffId == null) {
			throw new IllegalArgumentException("staffId is required");
		}
		return new Actor(staffId, role);
	}

	AuditEntry entry(String action, String targetType, UUID targetId) {
		return staffId == null ? AuditEntry.system(action, targetType, targetId.toString())
				: AuditEntry.staff(staffId, action, targetType, targetId.toString()).role(role);
	}

}
