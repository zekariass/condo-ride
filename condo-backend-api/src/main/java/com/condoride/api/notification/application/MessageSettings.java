package com.condoride.api.notification.application;

import java.util.Map;
import java.util.UUID;

import com.condoride.api.notification.infrastructure.PreferenceStore;
import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Which messages may reach a user's phone. The inbox shows them all (API specification §3.13). */
@Service
public class MessageSettings {

	private final PreferenceStore preferences;

	MessageSettings(PreferenceStore preferences) {
		this.preferences = preferences;
	}

	public Settings get(UUID userId) {
		Map<String, Boolean> chosen = preferences.of(userId);
		return new Settings(on(chosen, NoticeCategory.ROUTE_ALERT), on(chosen, NoticeCategory.REMINDER),
				on(chosen, NoticeCategory.NEWS));
	}

	@Transactional
	public Settings update(UUID userId, SettingsChange change) {
		save(userId, NoticeCategory.ROUTE_ALERT, change.routeAlerts());
		save(userId, NoticeCategory.REMINDER, change.reminders());
		save(userId, NoticeCategory.NEWS, change.news());
		return get(userId);
	}

	boolean mayReachPhone(UUID userId, NoticeCategory category) {
		return !category.optional() || on(preferences.of(userId), category);
	}

	private void save(UUID userId, NoticeCategory category, Boolean enabled) {
		if (enabled != null) {
			preferences.save(userId, category.name(), enabled);
		}
	}

	private static boolean on(Map<String, Boolean> chosen, NoticeCategory category) {
		return chosen.getOrDefault(category.name(), category.onByDefault());
	}

	@Schema(name = "MessageSettings")
	public record Settings(boolean routeAlerts, boolean reminders, boolean news) {
	}

	/** What is left out keeps its value. */
	@Schema(name = "MessageSettingsChange")
	public record SettingsChange(@Schema(types = { "boolean", "null" }) Boolean routeAlerts,
			@Schema(types = { "boolean", "null" }) Boolean reminders, @Schema(types = { "boolean", "null" }) Boolean news) {
	}

}
