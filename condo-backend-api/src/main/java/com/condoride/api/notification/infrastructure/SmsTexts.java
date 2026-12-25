package com.condoride.api.notification.infrastructure;

import java.time.Duration;
import java.util.Locale;

import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

/** SMS templates from {@code messages*.properties}, keyed {@code sms.*}. */
@Component
class SmsTexts {

	private final MessageSource messages;

	SmsTexts(MessageSource messages) {
		this.messages = messages;
	}

	String otp(String code, Duration validFor, String language) {
		return messages.getMessage("sms.otp", new Object[] { code, validFor.toMinutes() }, Locale.forLanguageTag(language));
	}

}
