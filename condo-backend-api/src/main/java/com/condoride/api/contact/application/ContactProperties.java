package com.condoride.api.contact.application;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Chat and calls between passenger and driver ({@code condoride.contact}, technical design §15.3).
 *
 * @param callsBefore the ride's departure, both see each other's phone number
 * @param openAfter the passenger got off, both can still write and call
 * @param lostAfter a trip that nobody ended is over this long after its planned arrival
 * @param messagesPerUser in all their chats
 * @param tellAgainAfter this long without a message, the next one is announced although older ones are still unread
 * @param retention of messages, whatever becomes of the accounts
 */
@Validated
@ConfigurationProperties("condoride.contact")
public record ContactProperties(@NotNull Duration callsBefore, @NotNull Duration openAfter, @NotNull Duration lostAfter,
		@NotNull Limit messagesPerUser, @NotNull Duration tellAgainAfter, @NotNull Duration retention) {
}
