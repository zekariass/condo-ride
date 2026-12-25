package com.condoride.api.settlement.api;

import java.util.List;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Who may do what with drivers' accounts. Roles do not include each other (W-18), so {@code PLATFORM_ADMIN} alone does
 * not pass. Deciding is in the admin module, with the approvals.
 */
final class AdminFinanceRoles {

	/** What drivers owe. Operations see it too, but neither approval requests nor bank references. */
	static final String READ_POSITIONS = "hasAnyRole('FINANCE_OFFICER','FINANCE_APPROVER','OPERATIONS_MANAGER')";

	static final String READ = "hasAnyRole('FINANCE_OFFICER','FINANCE_APPROVER')";

	static final String REQUEST = "hasRole('FINANCE_OFFICER')";

	private static final List<String> FINANCE = List.of("FINANCE_APPROVER", "FINANCE_OFFICER");

	private AdminFinanceRoles() {
	}

	/** The finance role of the caller, or {@code null} for operations. */
	static String finance() {
		List<String> held = SecurityContextHolder.getContext()
			.getAuthentication()
			.getAuthorities()
			.stream()
			.map(GrantedAuthority::getAuthority)
			.toList();
		return FINANCE.stream().filter(role -> held.contains("ROLE_" + role)).findFirst().orElse(null);
	}

}
