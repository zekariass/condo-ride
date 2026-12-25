package com.condoride.api.platform.security;

import java.util.UUID;

import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Server-side state behind a staff token, implemented by the Identity module. The {@code /admin/v1} chain asks it on
 * every request, so a revoked or expired session, or a disabled staff member, is locked out at once although the
 * token itself is still validly signed.
 */
public interface StaffSessionCheck {

	/** {@code true} when the session exists, belongs to {@code staffId}, is neither revoked nor expired, and the staff member is active. */
	boolean isActive(UUID staffId, UUID sessionId);

	/** Whether the staff member still uses a temporary password (see {@link StaffPasswordGate}). */
	boolean mustChangePassword(UUID staffId);

	/** The check as a JWT validator: a staff token without a valid {@code sid} claim is rejected. */
	static OAuth2TokenValidator<Jwt> validator(StaffSessionCheck check) {
		OAuth2TokenValidatorResult invalid = OAuth2TokenValidatorResult
			.failure(new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "The staff session has ended", null));
		return jwt -> {
			try {
				String sid = jwt.getClaimAsString(AccessTokens.SESSION_CLAIM);
				if (sid == null || jwt.getSubject() == null) {
					return invalid;
				}
				return check.isActive(UUID.fromString(jwt.getSubject()), UUID.fromString(sid))
						? OAuth2TokenValidatorResult.success() : invalid;
			}
			catch (IllegalArgumentException ex) {
				return invalid;
			}
		};
	}

}
