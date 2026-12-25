package com.condoride.api.driver.api;

import java.util.List;

import com.condoride.api.driver.application.Actor;
import com.condoride.api.platform.security.CurrentUser;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** The staff member calling the verification endpoints. PLATFORM_ADMIN alone is not enough (W-18). */
final class StaffActor {

	static final String DECIDE = "hasRole('VERIFICATION_OFFICER')";

	/** Read, suspend and reinstate. */
	static final String OVERSEE = "hasAnyRole('VERIFICATION_OFFICER','OPERATIONS_MANAGER')";

	private static final List<String> ROLES = List.of("ROLE_VERIFICATION_OFFICER", "ROLE_OPERATIONS_MANAGER");

	private StaffActor() {
	}

	static Actor current() {
		List<String> held = SecurityContextHolder.getContext()
			.getAuthentication()
			.getAuthorities()
			.stream()
			.map(GrantedAuthority::getAuthority)
			.toList();
		String role = ROLES.stream()
			.filter(held::contains)
			.findFirst()
			.map(authority -> authority.substring("ROLE_".length()))
			.orElse(null);
		return Actor.staff(CurrentUser.id(), role);
	}

}
