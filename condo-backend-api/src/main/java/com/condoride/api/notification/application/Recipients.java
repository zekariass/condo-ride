package com.condoride.api.notification.application;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Whom messages go to: language, time display, phone number and devices. The identity module implements it, because it
 * already depends on this one for sign-in codes (technical design §16).
 */
public interface Recipients {

	/** Empty for an account that may not sign in any more: nothing is sent to it. */
	default Optional<Recipient> find(UUID userId) {
		return Optional.ofNullable(findAll(List.of(userId)).get(userId));
	}

	/** By user id; those that {@link #find} would not find are left out. */
	Map<UUID, Recipient> findAll(Collection<UUID> userIds);

	/** The provider does not know this token any more. A newer one of the same device stays. */
	void forgetToken(UUID userId, String deviceId, String token);

	/**
	 * @param language {@code am} or {@code en}
	 * @param ethiopianClock hours counted from six in the morning; otherwise 24 hours
	 * @param devices only those with a push token
	 */
	record Recipient(UUID userId, String phoneE164, String language, boolean ethiopianClock, boolean ethiopianCalendar,
			List<Device> devices) {

		Optional<Device> device(String deviceId) {
			return devices.stream().filter(device -> device.deviceId().equals(deviceId)).findFirst();
		}

		/** Never print the phone number. */
		@Override
		public String toString() {
			return "Recipient[userId=" + userId + "]";
		}

	}

	/** @param platform ANDROID, IOS or WEB */
	record Device(String deviceId, String platform, String pushToken, Instant lastSeenAt) {

		boolean seenSince(Instant instant) {
			return lastSeenAt != null && lastSeenAt.isAfter(instant);
		}

		/** Never print the token. */
		@Override
		public String toString() {
			return "Device[platform=" + platform + "]";
		}

	}

}
