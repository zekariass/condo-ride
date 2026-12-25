package com.condoride.api.geo.infrastructure;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code condoride.routing.*}: the OSRM adapter and its labelled straight-line fallback (technical design §19).
 *
 * @param provider {@code osrm} (default) or {@code straight-line} (tests, or environments without OSRM)
 * @param baseUrl OSRM HTTP API, for example {@code http://localhost:55000}
 * @param profile OSRM profile in the URL path ({@code driving} for the car profile)
 * @param connectTimeout and {@code readTimeout}: past these the request fails and the fallback answers
 * @param fallbackDetourFactor straight-line distance × this factor approximates the road distance
 * @param fallbackSpeedKmh average speed used for fallback durations
 */
@ConfigurationProperties("condoride.routing")
public record RoutingProperties(@DefaultValue("osrm") String provider,
		@DefaultValue("http://localhost:55000") String baseUrl, @DefaultValue("driving") String profile,
		@DefaultValue("1s") Duration connectTimeout, @DefaultValue("3s") Duration readTimeout,
		@DefaultValue("1.3") double fallbackDetourFactor, @DefaultValue("22") double fallbackSpeedKmh) {

	public boolean straightLineOnly() {
		return "straight-line".equals(provider);
	}

}
