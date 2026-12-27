package com.condoride.api.notification.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.notification.application.MessageInbox.MessagePage;
import com.condoride.api.notification.application.MessageSettings.Settings;
import com.condoride.api.notification.infrastructure.MessageStore;
import com.condoride.api.notification.infrastructure.PreferenceStore;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.PersonalData;

import org.springframework.stereotype.Component;

/** The inbox and what somebody turned off. */
@Component
class NotificationPersonalData implements PersonalData {

	private static final int PAGE = 100;

	private final MessageInbox inbox;

	private final MessageSettings settings;

	private final MessageStore messages;

	private final PreferenceStore preferences;

	NotificationPersonalData(MessageInbox inbox, MessageSettings settings, MessageStore messages,
			PreferenceStore preferences) {
		this.inbox = inbox;
		this.settings = settings;
		this.messages = messages;
		this.preferences = preferences;
	}

	@Override
	public void erase(UUID userId, Instant now) {
		messages.deleteOf(userId);
		preferences.deleteOf(userId);
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		var rows = copy.table(Chapter.MESSAGES, "at", "title", "text", "read");
		String cursor = null;
		do {
			MessagePage page = inbox.page(userId, cursor, PAGE);
			page.items().forEach(message -> rows.row(message.createdAt(), message.title(), message.body(), message.read()));
			cursor = page.nextCursor();
		}
		while (cursor != null);
		Settings chosen = settings.get(userId);
		copy.table(Chapter.MESSAGE_SETTINGS, "routeAlerts", "reminders", "news")
			.row(chosen.routeAlerts(), chosen.reminders(), chosen.news());
	}

}
