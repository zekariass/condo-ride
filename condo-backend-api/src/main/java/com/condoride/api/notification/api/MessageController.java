package com.condoride.api.notification.api;

import java.util.UUID;

import com.condoride.api.notification.application.MessageInbox;
import com.condoride.api.notification.application.MessageInbox.MessagePage;
import com.condoride.api.notification.application.MessageSettings;
import com.condoride.api.notification.application.MessageSettings.Settings;
import com.condoride.api.notification.application.MessageSettings.SettingsChange;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The caller's messages and which of them reach the phone (API specification §2.1, §3.13). */
@Tag(name = "Messages")
@RestController
@RequestMapping("/v1/me")
class MessageController {

	private final MessageInbox inbox;

	private final MessageSettings settings;

	MessageController(MessageInbox inbox, MessageSettings settings) {
		this.inbox = inbox;
		this.settings = settings;
	}

	@Operation(operationId = "listMyMessages",
			summary = "My messages, newest first, in my language and time display; with the number of unread ones")
	@GetMapping("/messages")
	MessagePage messages(@RequestParam(required = false) String cursor,
			@RequestParam(required = false) @Min(1) @Max(100) Integer limit) {
		return inbox.page(CurrentUser.id(), cursor, limit);
	}

	@Operation(operationId = "markMyMessagesRead", summary = "Mark a message and all older ones as read")
	@PostMapping("/messages/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void markRead(@Valid @RequestBody MessagesRead request) {
		inbox.markRead(CurrentUser.id(), request.upTo());
	}

	@Operation(operationId = "getMyMessageSettings", summary = "Which optional messages may reach my phone")
	@GetMapping("/message-settings")
	Settings settings() {
		return settings.get(CurrentUser.id());
	}

	@Operation(operationId = "updateMyMessageSettings",
			summary = "Turn optional messages on or off; what is left out keeps its value")
	@PatchMapping("/message-settings")
	Settings update(@RequestBody SettingsChange change) {
		return settings.update(CurrentUser.id(), change);
	}

	/** @param upTo the newest message that was shown */
	@Schema(name = "MessagesRead")
	record MessagesRead(@NotNull UUID upTo) {
	}

}
