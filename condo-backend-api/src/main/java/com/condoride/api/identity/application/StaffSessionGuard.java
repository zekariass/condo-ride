package com.condoride.api.identity.application;

import java.time.Clock;
import java.util.UUID;

import com.condoride.api.identity.infrastructure.StaffUserStore;
import com.condoride.api.platform.security.StaffSessionCheck;

import org.springframework.stereotype.Component;

/** Answers the {@code /admin/v1} security chain's per-request question: is this staff session still open? */
@Component
class StaffSessionGuard implements StaffSessionCheck {

	private final StaffUserStore staff;

	private final Clock clock;

	StaffSessionGuard(StaffUserStore staff, Clock clock) {
		this.staff = staff;
		this.clock = clock;
	}

	@Override
	public boolean isActive(UUID staffId, UUID sessionId) {
		return staff.hasActiveSession(staffId, sessionId, clock.instant());
	}

	@Override
	public boolean mustChangePassword(UUID staffId) {
		return staff.mustChangePassword(staffId);
	}

}
