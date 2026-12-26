package com.condoride.api.notification.infrastructure;

import java.time.Duration;

import com.condoride.api.notification.application.SmsSender;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Default until an SMS aggregator is contracted (D-24): nothing is sent. */
@Component
@ConditionalOnProperty(name = "condoride.sms.provider", havingValue = "none", matchIfMissing = true)
class UnavailableSmsSender implements SmsSender {

	private static final Logger log = LoggerFactory.getLogger(UnavailableSmsSender.class);

	@Override
	public void sendOtp(String phoneE164, String code, Duration validFor, String language) {
		log.warn("SMS requested but no SMS provider is configured (condoride.sms.provider=none)");
		throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
	}

	@Override
	public String sendText(String phoneE164, String text) {
		throw new SmsNotSentException("NOT_CONFIGURED", false);
	}

}
