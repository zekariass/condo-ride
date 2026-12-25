package com.condoride.api.platform.web.idempotency;

import java.util.Set;

import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.parameters.HeaderParameter;
import org.springdoc.core.customizers.GlobalOperationCustomizer;

import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;

/** Lists the required {@code Idempotency-Key} header of every {@link Idempotent} endpoint in the OpenAPI contract. */
@Component
class IdempotencyKeyInContract implements GlobalOperationCustomizer {

	@Override
	public Operation customize(Operation operation, HandlerMethod method) {
		if (method.hasMethodAnnotation(Idempotent.class)) {
			var schema = new JsonSchema();
			schema.types(Set.of("string")).minLength(16).maxLength(64).pattern("^[A-Za-z0-9-]+$");
			operation.addParametersItem(new HeaderParameter().name(Idempotent.HEADER)
				.required(true)
				.description("One key per intended action; send the same key when repeating a request.")
				.schema(schema));
		}
		return operation;
	}

}
