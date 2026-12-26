package com.condoride.api.notification.infrastructure;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import com.condoride.api.notification.application.SmsSender;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import com.condoride.api.platform.security.DevOnlyEndpoint;

import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Local development and tests only ({@code condoride.sms.provider=dev-inbox}, any case): keeps the last messages in
 * memory instead of sending them, readable at {@code GET /dev/v1/sms-inbox}. Nothing is written to the log. It exposes
 * every sign-in code, so the application refuses to start with it unless the {@code local} or {@code test} profile is
 * active (an allow-list: an unknown or missing profile is refused too).
 */
@Component
@ConditionalOnProperty(name = DevSmsInbox.PROVIDER_PROPERTY, havingValue = DevSmsInbox.PROVIDER)
class DevSmsInbox implements SmsSender {

	static final String PROVIDER_PROPERTY = "condoride.sms.provider";

	static final String PROVIDER = "dev-inbox";

	private static final int CAPACITY = 50;

	private final Deque<Message> messages = new ArrayDeque<>();

	private final SmsTexts texts;

	private final Clock clock;

	DevSmsInbox(SmsTexts texts, Clock clock, Environment environment) {
		DevOnlyEndpoint.requireDevelopmentProfile(environment, "condoride.sms.provider=dev-inbox");
		this.texts = texts;
		this.clock = clock;
	}

	@Override
	public synchronized void sendOtp(String phoneE164, String code, Duration validFor, String language) {
		add(new Message(phoneE164, texts.otp(code, validFor, language), code, clock.instant()));
	}

	@Override
	public synchronized String sendText(String phoneE164, String text) {
		add(new Message(phoneE164, text, null, clock.instant()));
		return null;
	}

	private void add(Message message) {
		messages.addFirst(message);
		while (messages.size() > CAPACITY) {
			messages.removeLast();
		}
	}

	/** Newest first. */
	synchronized List<Message> forPhone(String phoneE164) {
		return messages.stream().filter(message -> message.to().equals(phoneE164)).toList();
	}

	/** @param code only for a sign-in code */
	record Message(String to, String text, String code, Instant sentAt) {
	}

}
