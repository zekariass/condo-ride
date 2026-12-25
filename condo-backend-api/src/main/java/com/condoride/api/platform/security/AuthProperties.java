package com.condoride.api.platform.security;

import java.time.Duration;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Access-token settings (technical design §20.1). The signing key is a private EC P-256 JWK (JSON, with a
 * {@code kid}) supplied through {@code CONDO_JWT_SIGNING_JWK}. Only profiles that set
 * {@code allowEphemeralSigningKey} (local, tests) may run without one; they generate a throwaway key at startup.
 *
 * @param issuer {@code iss} claim of every token
 * @param signingJwk private EC P-256 JWK JSON, or blank
 * @param allowEphemeralSigningKey generate a key at startup when none is configured
 * @param userAccessTokenTtl lifetime of rider/driver access tokens
 * @param staffAccessTokenTtl lifetime of staff access tokens, which is also the staff session length (8 hours)
 */
@Validated
@ConfigurationProperties("condoride.auth")
public record AuthProperties(@NotBlank String issuer, String signingJwk,
		boolean allowEphemeralSigningKey, @NotNull Duration userAccessTokenTtl, @NotNull Duration staffAccessTokenTtl) {

	/** {@code aud} of tokens for the mobile app ({@code /v1}). */
	public static final String USER_AUDIENCE = "condo-ride-app";

	/** {@code aud} of tokens for the staff console ({@code /admin/v1}). */
	public static final String STAFF_AUDIENCE = "condo-ride-admin";

}
