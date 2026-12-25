package com.condoride.api.driver.application;

import java.util.UUID;

import com.condoride.api.admin.application.AuditEntry;

/** Who changes a driver's status or documents: the driver, a staff member or the system (expiry job). */
public record Actor(String type, UUID id, String role) {

	/** @param role the staff role that authorised the call, for the audit log */
	public static Actor staff(UUID staffId, String role) {
		return new Actor("STAFF", staffId, role);
	}

	static Actor driver(UUID userId) {
		return new Actor("USER", userId, null);
	}

	static Actor system() {
		return new Actor("SYSTEM", null, null);
	}

	AuditEntry entry(String action, String targetType, UUID targetId) {
		return new AuditEntry(type, id, role, action, targetType, targetId.toString(), null, null, null);
	}

}
