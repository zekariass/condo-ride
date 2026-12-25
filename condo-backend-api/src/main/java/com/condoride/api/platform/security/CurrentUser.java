package com.condoride.api.platform.security;

import java.util.UUID;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/** The authenticated caller of the current request: a rider/driver on {@code /v1}, a staff member on {@code /admin/v1}. */
public final class CurrentUser {

	private CurrentUser() {
	}

	/** The caller's id (the token subject). Throws {@code UNAUTHENTICATED} when there is no token. */
	public static UUID id() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication instanceof JwtAuthenticationToken jwt) {
			return UUID.fromString(jwt.getToken().getSubject());
		}
		throw new ApiException(ErrorCode.UNAUTHENTICATED);
	}

	/** The staff session of the current {@code /admin/v1} request ({@code sid} claim). */
	public static UUID staffSessionId() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication instanceof JwtAuthenticationToken jwt
				&& jwt.getToken().getClaimAsString(AccessTokens.SESSION_CLAIM) instanceof String sid) {
			return UUID.fromString(sid);
		}
		throw new ApiException(ErrorCode.UNAUTHENTICATED);
	}

}
