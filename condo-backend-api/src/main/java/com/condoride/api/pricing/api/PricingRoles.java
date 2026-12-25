package com.condoride.api.pricing.api;

/**
 * Who may do what with prices. Roles do not include each other (W-18), so {@code PLATFORM_ADMIN} alone does not pass.
 * TODO(M2+): community-scoped assignments are not told apart from GLOBAL ones yet, as in the other admin modules.
 */
final class PricingRoles {

	static final String READ = "hasAnyRole('FINANCE_OFFICER','FINANCE_APPROVER','OPERATIONS_MANAGER')";

	static final String EDIT = "hasRole('FINANCE_OFFICER')";

	static final String DECIDE = "hasRole('FINANCE_APPROVER')";

	private PricingRoles() {
	}

}
