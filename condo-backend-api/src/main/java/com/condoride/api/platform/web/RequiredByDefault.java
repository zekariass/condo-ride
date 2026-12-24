package com.condoride.api.platform.web;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;

import org.springframework.stereotype.Component;

/**
 * Contract rule: every property of an API object is required unless it is declared nullable, for example with
 * {@code @Schema(types = {"string", "null"})}. The generated TypeScript types then match what the server sends
 * (null values are omitted from JSON, so a nullable property may also be absent).
 */
@Component
class RequiredByDefault implements GlobalOpenApiCustomizer {

	@Override
	@SuppressWarnings({ "rawtypes", "unchecked" })
	public void customise(OpenAPI openApi) {
		if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
			return;
		}
		for (Schema schema : openApi.getComponents().getSchemas().values()) {
			Map<String, Schema> properties = schema.getProperties();
			if (properties == null || properties.isEmpty()) {
				continue;
			}
			List<String> required = new ArrayList<>(schema.getRequired() == null ? List.of() : schema.getRequired());
			properties.forEach((name, property) -> {
				if (!isNullable(property) && !required.contains(name)) {
					required.add(name);
				}
			});
			required.sort(String::compareTo);
			schema.setRequired(required);
		}
	}

	@SuppressWarnings("rawtypes")
	private static boolean isNullable(Schema property) {
		return Boolean.TRUE.equals(property.getNullable())
				|| (property.getTypes() != null && property.getTypes().contains("null"));
	}

}
