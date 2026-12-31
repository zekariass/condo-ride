package com.condoride.api.notification.application;

import java.time.Duration;

/**
 * Sends SMS through the configured provider (technical design §4: a local Ethiopian aggregator, D-24 open).
 * Implementations never log message bodies or full phone numbers.
 */
public interface SmsSender {

	/** Whoever sends counts it here: what kind of SMS, and whether the provider accepted it. */
	String TALLY = "condoride.sms";

	/**
	 * Sends a sign-in code in the user's language ({@code am} or {@code en}).
	 *
	 * @throws com.condoride.api.platform.web.problem.ApiException {@code SERVICE_UNAVAILABLE} when no provider can
	 * deliver the message
	 */
	void sendOtp(String phoneE164, String code, Duration validFor, String language);

	/**
	 * Sends a finished text once; the caller tries again if that is worth it.
	 *
	 * @return the provider's id of the message, or {@code null}
	 * @throws SmsNotSentException with a code that is safe to store and to log
	 */
	String sendText(String phoneE164, String text);

	class SmsNotSentException extends RuntimeException {

		private final boolean worthRetrying;

		public SmsNotSentException(String errorCode, boolean worthRetrying) {
			super(errorCode);
			this.worthRetrying = worthRetrying;
		}

		public String errorCode() {
			return getMessage();
		}

		public boolean worthRetrying() {
			return worthRetrying;
		}

	}

}
