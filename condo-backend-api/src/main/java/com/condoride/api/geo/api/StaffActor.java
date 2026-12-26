package com.condoride.api.geo.api;

import java.util.List;

import com.condoride.api.geo.application.Actor;
import com.condoride.api.platform.security.CurrentUser;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/** The staff member calling {@code /admin/v1}: the JWT subject and the role that authorised the call. */
final class StaffActor {

	/**
	 * Who may manage geography. TODO(M2+): community-scoped OPERATIONS_MANAGER assignments
	 * ({@code identity.staff_role_assignments.scope_type = COMMUNITY}) should only edit their own communities.
	 */
	static final String GEO_ADMIN = "hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER')";

	/** Finance prices routes, so it may read them. Every change stays with {@link #GEO_ADMIN}. */
	static final String ROUTE_READER = "hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER','FINANCE_OFFICER','FINANCE_APPROVER')";

	/** Peak hours beside the demand reports that count them, and the communities a report can be narrowed to. */
	static final String DEMAND_READER = "hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER','ANALYST')";

	private static final List<String> ROLES = List.of("PLATFORM_ADMIN", "OPERATIONS_MANAGER");

	private StaffActor() {
	}

	static Actor current() {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		String role = authentication == null ? null : authentication.getAuthorities()
			.stream()
			.map(GrantedAuthority::getAuthority)
			.filter(authority -> authority.startsWith("ROLE_"))
			.map(authority -> authority.substring("ROLE_".length()))
			.filter(ROLES::contains)
			.findFirst()
			.orElse(null);
		return Actor.staff(CurrentUser.id(), role);
	}

}
