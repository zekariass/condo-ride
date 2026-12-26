package com.condoride.api.notification.application;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sends push messages through the configured provider ({@code condoride.push.provider}). Implementations never log a
 * token or a text, and answer with a {@link Result} instead of an exception.
 */
public interface PushSender {

	int MAX_BATCH = 100;

	int MAX_RECEIPTS = 1000;

	/** @param batch at most {@value #MAX_BATCH}; the results come in the same order */
	List<Result> send(List<Push> batch);

	/**
	 * What became of messages the provider had accepted.
	 *
	 * @param refs at most {@value #MAX_RECEIPTS}, from {@link Result#ref()}
	 * @return by ref; those the provider cannot tell about yet are left out
	 */
	Map<String, Result> receipts(Collection<String> refs);

	/**
	 * @param messageId a phone that gets the same message twice shows it once
	 * @param channelId the Android channel, as the app creates it: without a known one Android shows nothing
	 * @param data for the app: {@code type}, {@code messageId} and {@code target}
	 * @param timeToLive how long the provider may keep trying
	 */
	record Push(UUID messageId, UUID userId, String token, String platform, String channelId, String title, String body,
			Map<String, Object> data, Duration timeToLive) {

		/** Never print the token or the text. */
		@Override
		public String toString() {
			return "Push[messageId=" + messageId + "]";
		}

	}

	enum Outcome {

		SENT,
		/** The token does not exist any more. */
		UNREGISTERED,
		/** Trying again would not help. */
		REJECTED,
		/** Worth another try. */
		FAILED

	}

	/** @param ref for {@link #receipts}, or {@code null}; {@code errorCode} only when it was not sent */
	record Result(Outcome outcome, String ref, String errorCode) {

		public static Result sent(String ref) {
			return new Result(Outcome.SENT, ref, null);
		}

		public static Result unregistered() {
			return new Result(Outcome.UNREGISTERED, null, "UNREGISTERED");
		}

		public static Result rejected(String errorCode) {
			return new Result(Outcome.REJECTED, null, errorCode);
		}

		public static Result failed(String errorCode) {
			return new Result(Outcome.FAILED, null, errorCode);
		}

	}

}
