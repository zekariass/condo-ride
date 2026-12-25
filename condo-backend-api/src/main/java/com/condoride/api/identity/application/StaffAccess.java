package com.condoride.api.identity.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.identity.infrastructure.StaffUserStore;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.springframework.stereotype.Service;

/**
 * Staff role and scope checks for other modules (technical design §20.2). Reads the current assignments from the
 * database, so a role removed during a session stops working at once; the {@code roles} claim of the token
 * (role names only, for {@code hasRole} checks) may lag until the next sign-in.
 *
 * <pre>{@code
 * staffAccess.require(CurrentUser.id(), StaffRole.OPERATIONS_MANAGER, route.communityId());
 * }</pre>
 */
@Service
public class StaffAccess {

	private final StaffUserStore staff;

	StaffAccess(StaffUserStore staff) {
		this.staff = staff;
	}

	public List<StaffRoleAssignment> roles(UUID staffId) {
		return staff.roles(staffId)
			.stream()
			.map(row -> new StaffRoleAssignment(StaffRole.valueOf(row.getRole()),
					StaffRole.ScopeType.valueOf(row.getScopeType()), row.getScopeId()))
			.toList();
	}

	/** Whether the staff member holds {@code role} globally. */
	public boolean hasGlobalRole(UUID staffId, StaffRole role) {
		return roles(staffId).stream()
			.anyMatch(assignment -> assignment.role() == role && assignment.scopeType() == StaffRole.ScopeType.GLOBAL);
	}

	/**
	 * Whether the staff member may act as {@code role} in the community: a GLOBAL assignment of the role, or a
	 * COMMUNITY assignment for exactly this community. Roles do not imply each other (not even
	 * {@code PLATFORM_ADMIN}), so separation of duties such as finance dual control stays intact.
	 */
	public boolean hasRole(UUID staffId, StaffRole role, UUID communityId) {
		return roles(staffId).stream().anyMatch(assignment -> assignment.grants(role, communityId));
	}

	/** @throws ApiException {@code FORBIDDEN} unless {@link #hasRole} */
	public void require(UUID staffId, StaffRole role, UUID communityId) {
		if (!hasRole(staffId, role, communityId)) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
	}

}
