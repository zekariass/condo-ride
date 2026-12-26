package com.condoride.api.notification.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import com.condoride.api.notification.application.PushSender;
import com.condoride.api.notification.application.Recipients;
import com.condoride.api.platform.security.DevOnlyEndpoint;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Local development and tests only ({@code condoride.push.provider=dev-inbox}): keeps the last pushes in memory instead
 * of sending them, readable at {@code GET /dev/v1/push-inbox}. Like {@link DevSmsInbox} it refuses to start unless the
 * {@code local} or {@code test} profile is active.
 */
@Component
@ConditionalOnProperty(name = DevPushInbox.PROVIDER_PROPERTY, havingValue = DevPushInbox.PROVIDER)
class DevPushInbox implements PushSender {

	static final String PROVIDER_PROPERTY = "condoride.push.provider";

	static final String PROVIDER = "dev-inbox";

	private static final int CAPACITY = 200;

	private final Deque<Message> messages = new ArrayDeque<>();

	private final Recipients recipients;

	private final Clock clock;

	DevPushInbox(Recipients recipients, Clock clock, Environment environment) {
		DevOnlyEndpoint.requireDevelopmentProfile(environment, "condoride.push.provider=dev-inbox");
		this.recipients = recipients;
		this.clock = clock;
	}

	@Override
	public List<Result> send(List<Push> batch) {
		batch.forEach(push -> recipients.find(push.userId())
			.ifPresent(recipient -> add(new Message(recipient.phoneE164(), push.channelId(), push.title(), push.body(),
					push.data(), clock.instant()))));
		return batch.stream().map(push -> Result.sent(null)).toList();
	}

	@Override
	public Map<String, Result> receipts(Collection<String> refs) {
		return Map.of();
	}

	private synchronized void add(Message message) {
		messages.addFirst(message);
		while (messages.size() > CAPACITY) {
			messages.removeLast();
		}
	}

	/** Newest first. */
	synchronized List<Message> forPhone(String phoneE164) {
		return messages.stream().filter(message -> message.to().equals(phoneE164)).toList();
	}

	record Message(String to, String channelId, String title, String body, Map<String, Object> data, Instant sentAt) {
	}

}
