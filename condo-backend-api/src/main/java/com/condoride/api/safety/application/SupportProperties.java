package com.condoride.api.safety.application;

import java.time.Duration;

import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Help requests ({@code condoride.support}, technical design §15.2).
 *
 * @param openCasesPerUser that are not closed, at the same time
 * @param messagesPerUser new cases count too
 * @param reopenWithin a closed case goes on when the user writes within this time; later they start a new one
 */
@Validated
@ConfigurationProperties("condoride.support")
public record SupportProperties(@Min(1) int openCasesPerUser, @NotNull Limit messagesPerUser,
		@NotNull Duration reopenWithin) {
}
