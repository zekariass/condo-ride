package com.condoride.api.platform.web;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.models.GroupedOpenApi;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 3.1 contract served at {@code /v3/api-docs} (local and staging only) and exported to
 * {@code api/openapi.json} by {@code OpenApiExportTest}. The mobile app and condo-admin generate their
 * TypeScript types from that file.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfig {

	@Bean
	OpenAPI condoRideOpenApi() {
		return new OpenAPI()
			.info(new Info().title("Condo Ride API")
				.version("v1")
				.description("Route-based, schedule-first ride sharing. See docs/CONDO_RIDE_API_SPECIFICATION.md."))
			.addServersItem(new Server().url("/").description("Same origin"));
	}

	@Bean
	GroupedOpenApi allApis() {
		return GroupedOpenApi.builder().group("all").pathsToMatch("/v1/**", "/admin/v1/**", "/public/v1/**").build();
	}

}
