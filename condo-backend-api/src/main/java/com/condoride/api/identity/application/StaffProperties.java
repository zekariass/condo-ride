package com.condoride.api.identity.application;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Staff sign-in settings (technical design §20.1). The session length is {@code condoride.auth.staff-access-token-ttl}.
 *
 * @param mfaTokenTtl validity of the {@code mfaToken} returned by a correct password
 * @param mfaMaxAttempts wrong codes allowed per {@code mfaToken}
 * @param rateLimits sign-in rate limits
 * @param bootstrap first platform admin, created when there are no staff users
 */
@Validated
@ConfigurationProperties("condoride.staff")
public record StaffProperties(@NotNull Duration mfaTokenTtl, @Min(1) @Max(10) int mfaMaxAttempts,
		@Valid @NotNull RateLimits rateLimits, @DefaultValue Bootstrap bootstrap) {

	/** Shortest password accepted wherever a staff password is set. */
	public static final int MIN_PASSWORD_LENGTH = 12;

	public record RateLimits(@NotNull Limit loginPerEmail, @NotNull Limit loginPerIp, @NotNull Limit mfaPerIp,
			@NotNull Limit passwordChange) {
	}

	/**
	 * From {@code CONDO_BOOTSTRAP_ADMIN_EMAIL}, {@code CONDO_BOOTSTRAP_ADMIN_PASSWORD} and
	 * {@code CONDO_BOOTSTRAP_ADMIN_FULL_NAME}; ignored when the email is blank or staff users exist.
	 */
	public record Bootstrap(String email, String password, String fullName) {

		boolean configured() {
			return email != null && !email.isBlank();
		}

		/** Never print the password. */
		@Override
		public String toString() {
			return "Bootstrap[configured=" + configured() + "]";
		}

	}

}
