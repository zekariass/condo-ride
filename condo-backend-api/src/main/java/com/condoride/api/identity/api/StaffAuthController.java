package com.condoride.api.identity.api;

import java.time.Instant;

import com.condoride.api.identity.application.StaffManagement;
import com.condoride.api.identity.application.StaffProperties;
import com.condoride.api.identity.application.StaffSignIn;
import com.condoride.api.identity.application.StaffSignIn.MfaChallenge;
import com.condoride.api.identity.application.StaffSignIn.MfaEnrolment;
import com.condoride.api.identity.application.StaffSignIn.SignedIn;
import com.condoride.api.identity.application.StaffSignIn.StaffProfile;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Staff sign-in for condo-admin (API specification §2.9): password, then TOTP. Responses are never cached.
 * The four sign-in endpoints are public; {@code /me} and {@code /auth/logout} need a staff token.
 */
@Tag(name = "Staff auth")
@RestController
@RequestMapping("/admin/v1")
class StaffAuthController {

	private static final String MFA_TOKEN = "^[A-Za-z0-9_-]{43}$";

	private static final String CODE = "^[0-9]{6}$";

	private final StaffSignIn signIn;

	private final StaffManagement management;

	StaffAuthController(StaffSignIn signIn, StaffManagement management) {
		this.signIn = signIn;
		this.management = management;
	}

	@Operation(operationId = "staffLogin",
			summary = "Check email and password; returns a 5-minute mfaToken for the MFA step, never an access token")
	@PostMapping("/auth/login")
	ResponseEntity<StaffMfaChallenge> login(@Valid @RequestBody StaffLoginRequest request, HttpServletRequest http) {
		MfaChallenge challenge = signIn.login(request.email(), request.password(), http.getRemoteAddr());
		return noStore(new StaffMfaChallenge(challenge.mfaToken(), challenge.mfaTokenExpiresAt(),
				challenge.mfaEnrolled()));
	}

	@Operation(operationId = "staffMfaEnrol", summary = "Start TOTP enrolment for an account without MFA")
	@PostMapping("/auth/mfa/enrol")
	ResponseEntity<StaffMfaEnrolment> enrol(@Valid @RequestBody StaffMfaTokenRequest request, HttpServletRequest http) {
		MfaEnrolment enrolment = signIn.startEnrolment(request.mfaToken(), http.getRemoteAddr());
		return noStore(new StaffMfaEnrolment(enrolment.secret(), enrolment.otpauthUri()));
	}

	@Operation(operationId = "staffMfaEnrolConfirm",
			summary = "Confirm TOTP enrolment with the first code; starts the session")
	@PostMapping("/auth/mfa/enrol/confirm")
	ResponseEntity<StaffSession> confirmEnrolment(@Valid @RequestBody StaffMfaCodeRequest request,
			HttpServletRequest http) {
		return noStore(StaffSession.of(signIn.confirmEnrolment(request.mfaToken(), request.code(),
				http.getRemoteAddr(), http.getHeader(HttpHeaders.USER_AGENT))));
	}

	@Operation(operationId = "staffMfaVerify", summary = "Verify the authenticator code; starts the session")
	@PostMapping("/auth/mfa/verify")
	ResponseEntity<StaffSession> verify(@Valid @RequestBody StaffMfaCodeRequest request, HttpServletRequest http) {
		return noStore(StaffSession.of(signIn.verify(request.mfaToken(), request.code(), http.getRemoteAddr(),
				http.getHeader(HttpHeaders.USER_AGENT))));
	}

	@Operation(operationId = "staffLogout", summary = "End this staff session")
	@PostMapping("/auth/logout")
	ResponseEntity<Void> logout() {
		signIn.logout(CurrentUser.id(), CurrentUser.staffSessionId());
		return ResponseEntity.noContent().build();
	}

	@Operation(operationId = "getStaffMe", summary = "The signed-in staff member and their roles")
	@GetMapping("/me")
	ResponseEntity<StaffProfile> me() {
		return noStore(signIn.profile(CurrentUser.id()));
	}

	@Operation(operationId = "changeStaffPassword",
			summary = "Change the caller's own password; ends their other sessions")
	@PostMapping("/me/password")
	ResponseEntity<Void> changePassword(@Valid @RequestBody StaffPasswordChange request) {
		management.changeOwnPassword(CurrentUser.id(), CurrentUser.staffSessionId(), request.currentPassword(),
				request.newPassword());
		return ResponseEntity.noContent().build();
	}

	private static <T> ResponseEntity<T> noStore(T body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}

	record StaffLoginRequest(@NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Size(max = 256) String password) {

		@Override
		public String toString() {
			return "StaffLoginRequest[REDACTED]";
		}

	}

	record StaffPasswordChange(@NotBlank @Size(max = 256) String currentPassword,
			@NotBlank @Size(min = StaffProperties.MIN_PASSWORD_LENGTH, max = 256) String newPassword) {

		@Override
		public String toString() {
			return "StaffPasswordChange[REDACTED]";
		}

	}

	record StaffMfaTokenRequest(@NotBlank @Pattern(regexp = MFA_TOKEN) String mfaToken) {

		@Override
		public String toString() {
			return "StaffMfaTokenRequest[REDACTED]";
		}

	}

	record StaffMfaCodeRequest(@NotBlank @Pattern(regexp = MFA_TOKEN) String mfaToken,
			@NotBlank @Pattern(regexp = CODE) String code) {

		@Override
		public String toString() {
			return "StaffMfaCodeRequest[REDACTED]";
		}

	}

	/** @param mfaEnrolled {@code false}: continue with {@code /auth/mfa/enrol}; {@code true}: with {@code /auth/mfa/verify} */
	record StaffMfaChallenge(String mfaToken, Instant mfaTokenExpiresAt, boolean mfaEnrolled) {
	}

	/** @param secret base32, for typing into the app; {@code otpauthUri} is the same secret as a QR code payload */
	record StaffMfaEnrolment(String secret, String otpauthUri) {
	}

	/** An 8-hour staff session. There is no refresh token: sign in again when it expires. */
	record StaffSession(String accessToken, Instant accessTokenExpiresAt, StaffProfile staff) {

		static StaffSession of(SignedIn signedIn) {
			return new StaffSession(signedIn.accessToken(), signedIn.accessTokenExpiresAt(), signedIn.staff());
		}

	}

}
