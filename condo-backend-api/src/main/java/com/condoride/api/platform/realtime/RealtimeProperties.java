package com.condoride.api.platform.realtime;

import java.time.Duration;
import java.util.List;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * WebSocket settings ({@code condoride.realtime}).
 *
 * @param allowedOrigins browser origins besides the API's own; requests without an {@code Origin} are always accepted
 * @param connectTimeout how long a connection may stay open without a CONNECT frame
 * @param accessRecheck how long the permission to follow a vehicle's position is remembered
 */
@Validated
@ConfigurationProperties("condoride.realtime")
record RealtimeProperties(@DefaultValue List<String> allowedOrigins, @NotNull Duration connectTimeout,
		@NotNull Duration accessRecheck) {

}
