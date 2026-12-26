package com.condoride.api.notification.application;

import java.time.Duration;
import java.time.LocalTime;
import java.util.List;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Delivery of messages ({@code condoride.notification}, technical design §16).
 *
 * @param deliverAtOnce right after a message is stored; otherwise only the job sends
 * @param lease how long one instance may take to send what it has claimed, before another may try
 * @param retryAfter the pauses between the attempts: one attempt more than there are pauses
 * @param deviceFreshFor a device not seen for longer does not count as reachable
 * @param quietFrom and {@code quietUntil}: quiet hours in Addis Ababa
 * @param urgentBefore a ride that departs before this time of the morning is worth waking somebody for
 * @param smsPerDay messages by SMS to one user a day, {@code routeAlertSmsPerDay} of them route alerts
 * @param smsPlatform all messages by SMS together; sign-in codes have a ceiling of their own
 * @param receiptAfter when the provider is asked what became of a push; given up after {@code receiptUntil}
 * @param retention how long users can read their messages
 */
@Validated
@ConfigurationProperties("condoride.notification")
public record NotificationProperties(boolean deliverAtOnce, @NotNull Duration lease,
		@NotEmpty List<Duration> retryAfter, @NotNull Duration deviceFreshFor, @NotNull LocalTime quietFrom,
		@NotNull LocalTime quietUntil, @NotNull LocalTime urgentBefore, @Min(0) int smsPerDay,
		@Min(0) int routeAlertSmsPerDay, @NotNull Limit smsPlatform, @NotNull Duration receiptAfter,
		@NotNull Duration receiptUntil, @NotNull Duration retention) {

	int maxAttempts() {
		return retryAfter.size() + 1;
	}

}
