package com.condoride.api.identity.application;

import java.util.UUID;

import com.condoride.api.identity.application.StaffRole.ScopeType;
import io.swagger.v3.oas.annotations.media.Schema;

/** One role of a staff member; {@code scopeId} is the community for {@code COMMUNITY} scope, else null. */
public record StaffRoleAssignment(StaffRole role, ScopeType scopeType,
		@Schema(types = { "string", "null" }, format = "uuid") UUID scopeId) {

	public static StaffRoleAssignment global(StaffRole role) {
		return new StaffRoleAssignment(role, ScopeType.GLOBAL, null);
	}

	public static StaffRoleAssignment community(StaffRole role, UUID communityId) {
		return new StaffRoleAssignment(role, ScopeType.COMMUNITY, communityId);
	}

	public StaffRoleAssignment {
		if ((scopeType == ScopeType.GLOBAL) != (scopeId == null)) {
			throw new IllegalArgumentException("GLOBAL assignments have no scope id; COMMUNITY assignments need one");
		}
	}

	/** Whether this assignment grants {@code wanted} for the community (a GLOBAL assignment covers every community). */
	boolean grants(StaffRole wanted, UUID communityId) {
		return role == wanted && (scopeType == ScopeType.GLOBAL || scopeId.equals(communityId));
	}

}
