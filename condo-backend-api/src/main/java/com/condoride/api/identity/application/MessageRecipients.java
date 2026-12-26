package com.condoride.api.identity.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.identity.domain.User.CalendarDisplay;
import com.condoride.api.identity.domain.User.TimeDisplay;
import com.condoride.api.identity.infrastructure.DeviceStore;
import com.condoride.api.identity.infrastructure.UserStore;
import com.condoride.api.identity.infrastructure.UserStore.Addressee;
import com.condoride.api.notification.application.Recipients;

import org.springframework.stereotype.Component;

/** Accounts as the notification module sees them. */
@Component
class MessageRecipients implements Recipients {

	private final UserStore users;

	private final DeviceStore devices;

	MessageRecipients(UserStore users, DeviceStore devices) {
		this.users = users;
		this.devices = devices;
	}

	@Override
	public Map<UUID, Recipient> findAll(Collection<UUID> userIds) {
		List<Addressee> found = users.addressees(userIds).stream().filter(user -> user.status().maySignIn()).toList();
		Map<UUID, List<Device>> byUser = devices.withPushToken(found.stream().map(Addressee::id).toList(),
				row -> new Device(row.deviceId(), row.platform(), row.pushToken(), row.lastSeenAt()));
		return found.stream()
			.collect(Collectors.toMap(Addressee::id,
					user -> new Recipient(user.id(), user.phoneE164(), user.language().equals("am") ? "am" : "en",
							user.timeDisplay() == TimeDisplay.ETHIOPIAN, user.calendarDisplay() == CalendarDisplay.ETHIOPIAN,
							byUser.getOrDefault(user.id(), List.of()))));
	}

	@Override
	public void forgetToken(UUID userId, String deviceId, String token) {
		devices.removeToken(userId, deviceId, token);
	}

}
