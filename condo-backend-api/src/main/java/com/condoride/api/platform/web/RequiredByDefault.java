package com.condoride.api.platform.web;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.JsonSchema;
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
			properties.replaceAll((name, property) -> nullableReference(property));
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
		if (Boolean.TRUE.equals(property.getNullable()) || allowsNull(property)) {
			return true;
		}
		List<Schema> options = property.getAnyOf() == null ? List.of() : property.getAnyOf();
		return options.stream().anyMatch(RequiredByDefault::allowsNull);
	}

	@SuppressWarnings("rawtypes")
	private static boolean allowsNull(Schema schema) {
		return schema.getTypes() != null && schema.getTypes().contains("null");
	}

	/**
	 * A nullable object property ({@code @Schema(nullable = true)} on a record component) comes out as
	 * {@code {"type": "null", "$ref": …}}, which in OpenAPI 3.1 allows only null. Rewrite it as
	 * {@code anyOf: [{$ref}, {type: null}]}.
	 */
	@SuppressWarnings({ "rawtypes", "unchecked" })
	private static Schema nullableReference(Schema property) {
		if (property.get$ref() == null || !isNullable(property)) {
			return property;
		}
		Schema reference = new JsonSchema().$ref(property.get$ref());
		Schema nullType = new JsonSchema().types(new LinkedHashSet<>(List.of("null")));
		Schema rewritten = new JsonSchema().anyOf(List.of(reference, nullType));
		rewritten.setDescription(property.getDescription());
		return rewritten;
	}

}
