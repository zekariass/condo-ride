package com.condoride.api.platform.ratelimit;

import java.time.Duration;
import java.util.Map;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

/** {@code 429 RATE_LIMITED} with a {@code Retry-After} header and a {@code retryAfterSeconds} problem member. */
public class RateLimitedException extends ApiException {

	private final Duration retryAfter;

	public RateLimitedException(Duration retryAfter) {
		super(ErrorCode.RATE_LIMITED, null, new Object[0], Map.of("retryAfterSeconds", retryAfter.toSeconds()));
		this.retryAfter = retryAfter;
	}

	public Duration retryAfter() {
		return retryAfter;
	}

}
