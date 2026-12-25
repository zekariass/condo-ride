package com.condoride.api.identity.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.domain.User.CalendarDisplay;
import com.condoride.api.identity.domain.User.Role;
import com.condoride.api.identity.domain.User.Status;
import com.condoride.api.identity.domain.User.TimeDisplay;
import io.swagger.v3.oas.annotations.media.Schema;

/** The caller's own profile. The full phone number is returned only to its owner. */
record MeResponse(UUID id, String phone, @Schema(types = { "string", "null" }) String firstName,
		@Schema(types = { "string", "null" }) String lastName, String preferredLanguage, TimeDisplay timeDisplay,
		CalendarDisplay calendarDisplay, Status status, List<Role> roles, List<String> capabilities, int version) {

	static MeResponse of(User user, List<String> capabilities) {
		return new MeResponse(user.id(), user.phoneE164(), user.firstName(), user.lastName(), user.preferredLanguage(),
				user.timeDisplay(), user.calendarDisplay(), user.status(), user.roles(), capabilities, user.version());
	}

}
