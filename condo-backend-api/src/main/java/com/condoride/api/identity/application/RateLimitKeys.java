package com.condoride.api.identity.application;

import java.util.Locale;

import com.condoride.api.platform.ratelimit.RateLimiter;

import org.springframework.stereotype.Component;

/**
 * The identifiers in sign-in rate-limit keys, never in clear (technical design §20.4): HMAC-SHA256 with the server
 * pepper ({@code CONDO_OTP_PEPPER}), so a dump of Redis does not reveal phone numbers, emails or addresses, not even
 * by trying every possible number. Each kind of identifier has its own label, so equal values of different kinds do
 * not share a counter.
 */
@Component
class RateLimitKeys {

	private final String pepper;

	RateLimitKeys(IdentityProperties properties) {
		this.pepper = properties.otp().pepper();
	}

	/** A normalised E.164 number. */
	String phone(String phoneE164) {
		return hash("phone", phoneE164);
	}

	String device(String deviceId) {
		return hash("device", deviceId);
	}

	/** Case-insensitive, like the {@code citext} column. */
	String email(String email) {
		return hash("email", email.strip().toLowerCase(Locale.ROOT));
	}

	/** The client address, counted per IPv4 address or IPv6 /64 ({@link RateLimiter#ipBucket(String)}). */
	String ip(String address) {
		return hash("ip", RateLimiter.ipBucket(address));
	}

	private String hash(String kind, String value) {
		return Secrets.hmacSha256(pepper, "rl:" + kind + ":" + value).substring(0, 32);
	}

}
