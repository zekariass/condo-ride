package com.condoride.api.geo.application;

/** Small helpers for optional text fields of admin requests. */
final class Strings {

	private Strings() {
	}

	static String trimToNull(String value) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		return stripped.isEmpty() ? null : stripped;
	}

	/** {@code value} when given, else {@code current}. */
	static String or(String value, String current) {
		return value == null ? current : value;
	}

	/** {@code value} stripped when given (an empty string clears an optional field), else {@code current}. */
	static String orStripped(String value, String current) {
		return value == null ? current : trimToNull(value);
	}

}
