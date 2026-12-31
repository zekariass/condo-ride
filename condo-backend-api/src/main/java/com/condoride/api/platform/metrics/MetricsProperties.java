package com.condoride.api.platform.metrics;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * @param token what the monitoring shows to read {@code /actuator/prometheus}; empty: nobody can read it
 * @param refresh how often the {@link Level}s are read; zero: never by themselves (tests)
 */
@Validated
@ConfigurationProperties("condoride.metrics")
public record MetricsProperties(@NotNull String token, @NotNull Duration refresh) {

	/** Without the token nobody reads the numbers. */
	public boolean on() {
		return !token.isBlank();
	}

	@Override
	public String toString() {
		return "MetricsProperties[on=" + on() + ", refresh=" + refresh + "]";
	}

}
