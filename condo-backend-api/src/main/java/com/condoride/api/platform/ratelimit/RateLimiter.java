package com.condoride.api.platform.ratelimit;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Fixed-window counters in Redis (technical design §20.4). Redis holds only transient counters; nothing
 * authoritative. Keys must not contain personal data in clear: callers pass a hashed or opaque identifier (for an
 * IP address, hash {@link #ipBucket(String)}).
 */
@Component
public class RateLimiter {

	private static final String PREFIX = "rl:";

	/**
	 * One round trip, atomic: counts the hit and makes sure the counter expires. {@code PEXPIRE} on the first hit
	 * starts the window; a counter found without a TTL (for example written by an older, non-atomic version) gets
	 * one again, so no key can lock a phone or an address forever. Returns {@code {count, pttl}}.
	 */
	private static final RedisScript<List> HIT = RedisScript.of("""
			local count = redis.call('INCR', KEYS[1])
			if count == 1 then
			  redis.call('PEXPIRE', KEYS[1], ARGV[1])
			end
			local ttl = redis.call('PTTL', KEYS[1])
			if ttl == -1 then
			  redis.call('PEXPIRE', KEYS[1], ARGV[1])
			  ttl = tonumber(ARGV[1])
			end
			return {count, ttl}
			""", List.class);

	private final StringRedisTemplate redis;

	RateLimiter(StringRedisTemplate redis) {
		this.redis = redis;
	}

	/**
	 * Counts one hit for {@code key} and throws {@link RateLimitedException} once more than {@code limit} hits
	 * fall in the current window. {@code Retry-After} is the time left in the window, rounded up to whole seconds.
	 */
	public void hit(String key, Limit limit) {
		List<?> result = redis.execute(HIT, List.of(PREFIX + key), Long.toString(limit.window().toMillis()));
		long count = ((Number) result.get(0)).longValue();
		if (count > limit.max()) {
			long ttlMillis = ((Number) result.get(1)).longValue();
			long seconds = ttlMillis <= 0 ? 1 : (ttlMillis + 999) / 1000;
			throw new RateLimitedException(Duration.ofSeconds(seconds));
		}
	}

	/** Removes a counter, for example the resend cooldown after a code could not be sent. */
	public void reset(String key) {
		redis.delete(PREFIX + key);
	}

	/**
	 * The part of a client address that a rate limit counts (hash it before use in a key): an IPv4 address as is,
	 * an IPv6 address by its /64 prefix, because one subscriber usually holds a whole /64 and can change the lower
	 * bits at will. IPv4-mapped IPv6 addresses count as IPv4. Never resolves host names; a value that is not an IP
	 * literal is returned unchanged.
	 */
	public static String ipBucket(String address) {
		if (address == null || address.isBlank()) {
			return "unknown";
		}
		String literal = address.strip();
		if (literal.startsWith("[") && literal.endsWith("]")) {
			literal = literal.substring(1, literal.length() - 1);
		}
		int zone = literal.indexOf('%');
		if (zone > 0) {
			literal = literal.substring(0, zone);
		}
		InetAddress parsed;
		try {
			parsed = InetAddress.ofLiteral(literal);
		}
		catch (IllegalArgumentException ex) {
			return literal;
		}
		if (parsed instanceof Inet4Address) {
			return parsed.getHostAddress();
		}
		if (parsed instanceof Inet6Address) {
			byte[] bytes = parsed.getAddress();
			return HexFormat.of().formatHex(bytes, 0, 8) + "::/64";
		}
		return literal;
	}

	/** At most {@code max} hits per {@code window}. */
	public record Limit(int max, Duration window) {

		public Limit {
			if (max < 1 || window.isNegative() || window.isZero()) {
				throw new IllegalArgumentException("invalid rate limit");
			}
		}

	}

}
