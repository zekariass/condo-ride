package com.condoride.api.notification.application;

import java.time.Duration;

/**
 * Sends SMS through the configured provider (technical design §4: a local Ethiopian aggregator, D-24 open).
 * Implementations never log message bodies or full phone numbers.
 */
public interface SmsSender {

	/**
	 * Sends a sign-in code in the user's language ({@code am} or {@code en}).
	 *
	 * @throws com.condoride.api.platform.web.problem.ApiException {@code SERVICE_UNAVAILABLE} when no provider can
	 * deliver the message
	 */
	void sendOtp(String phoneE164, String code, Duration validFor, String language);

}
