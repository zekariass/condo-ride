package com.condoride.api.identity.application;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Phone sign-in settings (technical design §20.1). Values for staging and production come from the environment;
 * {@code otpPepper} is a secret ({@code CONDO_OTP_PEPPER}).
 *
 * @param refreshTokenTtl lifetime of one refresh token
 * @param refreshRetryGrace how long after a rotation the same device may present the old refresh token again
 * (a retry after a lost response) without that counting as reuse
 * @param timeToChangeMind how long a closed account can be brought back before it is erased, in whole days
 */
@Validated
@ConfigurationProperties("condoride.identity")
public record IdentityProperties(@Valid @NotNull Otp otp, @NotNull Duration refreshTokenTtl,
		@NotNull Duration refreshRetryGrace, @NotNull Duration timeToChangeMind, @Valid @NotNull RateLimits rateLimits) {

	/**
	 * @param length digits per code
	 * @param ttl validity of one code
	 * @param maxAttempts wrong guesses allowed per code
	 * @param resendAfter minimum gap between two codes for the same phone
	 * @param pepper HMAC key for code hashes
	 */
	public record Otp(@Min(4) @Max(8) int length, @NotNull Duration ttl, @Min(1) int maxAttempts,
			@NotNull Duration resendAfter, @NotBlank String pepper) {
	}

	/**
	 * Rate limits for signing in and for copies of one's own data. IPs count per IPv4 address or IPv6 /64.
	 *
	 * @param smsGlobal every sign-in SMS of the whole platform: a ceiling against SMS pumping (toll fraud)
	 */
	public record RateLimits(@NotNull Limit otpPerPhone, @NotNull Limit otpPerDevice, @NotNull Limit otpPerIp,
			@NotNull Limit smsGlobal, @NotNull Limit verifyPerIp, @NotNull Limit refreshPerIp,
			@NotNull Limit dataCopiesPerUser) {
	}

}
