package com.condoride.api.platform.web.problem;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Collects business-rule field errors and raises them together as {@code VALIDATION_FAILED} with
 * {@code errors: [{field, message}]} (API specification §1.5), the same shape as bean-validation failures.
 *
 * <pre>{@code
 * FieldErrors errors = new FieldErrors();
 * if (locations.size() < 2) errors.add("locations", "at least 2 locations are required");
 * errors.throwIfAny();
 * }</pre>
 */
public final class FieldErrors {

	private final List<Map<String, String>> errors = new ArrayList<>();

	public FieldErrors add(String field, String message) {
		errors.add(Map.of("field", field, "message", message));
		return this;
	}

	public boolean isEmpty() {
		return errors.isEmpty();
	}

	public void throwIfAny() {
		if (!errors.isEmpty()) {
			throw exception();
		}
	}

	public ApiException exception() {
		return new ApiException(ErrorCode.VALIDATION_FAILED, null, new Object[0], Map.of("errors", List.copyOf(errors)));
	}

	/** A single field error, thrown at once. */
	public static ApiException of(String field, String message) {
		return new FieldErrors().add(field, message).exception();
	}

}
