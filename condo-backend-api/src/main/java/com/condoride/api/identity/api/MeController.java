package com.condoride.api.identity.api;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;

import com.condoride.api.identity.application.Profiles;
import com.condoride.api.identity.application.Profiles.Grant;
import com.condoride.api.identity.application.Profiles.ProfileChange;
import com.condoride.api.identity.domain.PersonNames;
import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.domain.User.CalendarDisplay;
import com.condoride.api.identity.domain.User.TimeDisplay;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own account (API specification §2.1). Responses carry {@code ETag: "<version>"}. */
@Tag(name = "Me")
@RestController
@RequestMapping("/v1/me")
class MeController {

	private static final String NAME_RULES = "1-60 characters after removing surrounding space; no control or "
			+ "invisible characters, < or >";

	private static final java.util.regex.Pattern VERSION = java.util.regex.Pattern.compile("^[0-9]{1,9}$");

	private final Profiles profiles;

	MeController(Profiles profiles) {
		this.profiles = profiles;
	}

	@Operation(operationId = "getMe", summary = "My profile, roles and capabilities")
	@GetMapping
	ResponseEntity<MeResponse> me() {
		return respond(profiles.get(CurrentUser.id()));
	}

	@Operation(operationId = "updateMe",
			summary = "Change name, language or time/calendar display; send If-Match to reject concurrent edits")
	@PatchMapping
	ResponseEntity<MeResponse> update(@Valid @RequestBody MePatch patch,
			@RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
		FieldErrors errors = new FieldErrors();
		String firstName = name("firstName", patch.firstName(), errors);
		String lastName = name("lastName", patch.lastName(), errors);
		errors.throwIfAny();
		User updated = profiles.update(CurrentUser.id(), ifMatch(ifMatch), new ProfileChange(firstName, lastName,
				patch.language(), patch.timeDisplay(), patch.calendarDisplay()));
		return respond(updated);
	}

	@Operation(operationId = "registerDevice", summary = "Register or update this device's push token")
	@PutMapping("/devices/{deviceId}")
	ResponseEntity<Void> registerDevice(@PathVariable @Pattern(regexp = AuthController.DEVICE_ID) String deviceId,
			@Valid @RequestBody DeviceRequest request) {
		profiles.registerDevice(CurrentUser.id(), deviceId, request.platform(), request.pushToken(), request.appVersion());
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "recordConsents", summary = "Record consent grants and withdrawals")
	@PostMapping("/consents")
	ResponseEntity<Void> consents(@Valid @RequestBody ConsentsRequest request) {
		profiles.recordConsents(CurrentUser.id(),
				request.grants().stream().map(grant -> new Grant(grant.type(), grant.documentVersion())).toList(),
				request.withdrawals());
		return ResponseEntity.noContent().build();
	}

	private ResponseEntity<MeResponse> respond(User user) {
		return ResponseEntity.ok()
			.eTag("\"" + user.version() + "\"")
			.cacheControl(CacheControl.noStore())
			.body(MeResponse.of(user, profiles.capabilities(user)));
	}

	/**
	 * {@code If-Match} (RFC 9110 §13.1.1) against {@code ETag: "<version>"}: {@code *} matches any version; otherwise
	 * a comma-separated list of entity tags, compared strongly, so a weak tag ({@code W/"3"}) never matches.
	 * {@code null} when the header is absent. A malformed header is {@code PRECONDITION_FAILED}.
	 */
	static IntPredicate ifMatch(String header) {
		if (header == null || header.isBlank()) {
			return null;
		}
		Set<Integer> versions = new HashSet<>();
		int i = 0;
		while (i < header.length()) {
			char c = header.charAt(i);
			if (c == ' ' || c == '\t' || c == ',') {
				i++;
				continue;
			}
			if (c == '*') {
				return version -> true;
			}
			boolean weak = header.startsWith("W/", i);
			int open = weak ? i + 2 : i;
			int close = open < header.length() && header.charAt(open) == '"' ? header.indexOf('"', open + 1) : -1;
			if (close < 0) {
				throw new ApiException(ErrorCode.PRECONDITION_FAILED);
			}
			String tag = header.substring(open + 1, close);
			if (!weak && VERSION.matcher(tag).matches()) {
				versions.add(Integer.valueOf(tag));
			}
			i = close + 1;
		}
		return versions::contains;
	}

	/** Absent stays absent (keep the stored name); present is stripped, then checked ({@link PersonNames}). */
	private static String name(String field, String value, FieldErrors errors) {
		if (value == null) {
			return null;
		}
		String stripped = PersonNames.strip(value);
		String problem = PersonNames.problem(stripped);
		if (problem != null) {
			errors.add(field, problem);
		}
		return stripped;
	}

	record MePatch(@Schema(types = { "string", "null" }, description = NAME_RULES) @Size(max = 256) String firstName,
			@Schema(types = { "string", "null" }, description = NAME_RULES) @Size(max = 256) String lastName,
			@Schema(types = { "string", "null" }) @Pattern(regexp = "^(am|en)$") String language,
			@Schema(types = { "string", "null" }) TimeDisplay timeDisplay,
			@Schema(types = { "string", "null" }) CalendarDisplay calendarDisplay) {
	}

	record DeviceRequest(@NotBlank @Pattern(regexp = "^(ANDROID|IOS|WEB)$") String platform,
			@Schema(types = { "string", "null" }) @Size(max = 256) String pushToken,
			@Schema(types = { "string", "null" }) @Size(max = 32) String appVersion) {
	}

	record ConsentsRequest(@NotNull List<@Valid ConsentGrant> grants,
			@NotNull List<@Pattern(regexp = CONSENT_TYPES) String> withdrawals) {
	}

	record ConsentGrant(@NotBlank @Pattern(regexp = CONSENT_TYPES) String type,
			@NotBlank @Size(max = 40) String documentVersion) {
	}

	static final String CONSENT_TYPES = "^(TERMS|PRIVACY|MARKETING|TRUSTED_CONTACT_SHARING|ANALYTICS)$";

}
