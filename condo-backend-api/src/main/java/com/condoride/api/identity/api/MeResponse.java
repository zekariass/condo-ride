package com.condoride.api.identity.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.admin.application.AppConfigProperties.PolicyChange;
import com.condoride.api.identity.application.Profiles.NewPolicy;
import com.condoride.api.identity.application.Profiles.PolicyDocument;
import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.domain.User.CalendarDisplay;
import com.condoride.api.identity.domain.User.Role;
import com.condoride.api.identity.domain.User.Status;
import com.condoride.api.identity.domain.User.TimeDisplay;
import io.swagger.v3.oas.annotations.media.Schema;

/** The caller's own profile. The full phone number is returned only to its owner. */
record MeResponse(UUID id, String phone, @Schema(types = { "string", "null" }) String firstName,
		@Schema(types = { "string", "null" }) String lastName, String preferredLanguage, TimeDisplay timeDisplay,
		CalendarDisplay calendarDisplay, Status status, List<Role> roles, List<String> capabilities, int version,
		@Schema(description = "The current terms or privacy policy, while this person has agreed only to an earlier version") List<NewPolicyView> newPolicies) {

	static MeResponse of(User user, List<String> capabilities, List<NewPolicy> newPolicies) {
		return new MeResponse(user.id(), user.phoneE164(), user.firstName(), user.lastName(), user.preferredLanguage(),
				user.timeDisplay(), user.calendarDisplay(), user.status(), user.roles(), capabilities, user.version(),
				newPolicies.stream().map(NewPolicyView::of).toList());
	}

	record NewPolicyView(PolicyDocument document, String version,
			@Schema(types = { "string", "null" }, format = "date", description = "First day it applies to this person") LocalDate from,
			@Schema(types = { "string", "null" }, description = "What changes, in a sentence or two") String changeEn,
			@Schema(types = { "string", "null" }) String changeAm) {

		static NewPolicyView of(NewPolicy policy) {
			PolicyChange change = policy.change();
			return change == null ? new NewPolicyView(policy.document(), policy.version(), null, null, null)
					: new NewPolicyView(policy.document(), policy.version(), change.from(), change.en(), change.am());
		}

	}

}
