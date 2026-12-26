package com.condoride.api.notification.infrastructure;

import java.net.URI;
import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Expo's push service ({@code condoride.push.expo}).
 *
 * @param accessToken needed only when "enhanced push security" is on for the Expo project; empty otherwise
 */
@Validated
@ConfigurationProperties("condoride.push.expo")
record ExpoPushProperties(@NotNull URI baseUrl, String accessToken, @NotNull Duration connectTimeout,
		@NotNull Duration readTimeout) {

	/** Never print the token. */
	@Override
	public String toString() {
		return "ExpoPushProperties[baseUrl=" + baseUrl + "]";
	}

}
