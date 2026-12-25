package com.condoride.api.identity.application;

/** Staff roles (product requirements §17, database design §3 {@code staff_role_assignments.role}). */
public enum StaffRole {

	PLATFORM_ADMIN, OPERATIONS_MANAGER, VERIFICATION_OFFICER, FINANCE_OFFICER, FINANCE_APPROVER, SUPPORT_AGENT,
	SAFETY_OFFICER, ANALYST;

	/** Where a role assignment applies: everywhere, or one community ({@code scopeId}). */
	public enum ScopeType {
		GLOBAL, COMMUNITY
	}

}
