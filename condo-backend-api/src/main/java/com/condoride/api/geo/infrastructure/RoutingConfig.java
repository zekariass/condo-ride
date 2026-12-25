package com.condoride.api.geo.infrastructure;

import com.condoride.api.geo.application.RoutingProvider;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Wires the {@link RoutingProvider}: OSRM with the straight-line fallback, or the fallback alone. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RoutingProperties.class)
class RoutingConfig {

	@Bean
	RoutingProvider routingProvider(RoutingProperties properties, RestClient.Builder builder) {
		StraightLineRouting straightLine = new StraightLineRouting(properties.fallbackDetourFactor(),
				properties.fallbackSpeedKmh());
		if (properties.straightLineOnly()) {
			return straightLine;
		}
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(properties.connectTimeout());
		requestFactory.setReadTimeout(properties.readTimeout());
		RestClient client = builder.clone().baseUrl(properties.baseUrl()).requestFactory(requestFactory).build();
		return new OsrmRoutingProvider(client, properties.profile(), straightLine);
	}

}
