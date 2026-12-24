package com.condoride.api.platform.web.paging;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

/**
 * Opaque keyset cursors. A cursor holds the sort-key values of the last row of the previous page, for example
 * {@code [departureAt, rideId]}; the next query continues with {@code (departure_at, id) > (?, ?)}.
 * Cursors are not signed: they only select a position in results the caller may already see.
 */
public final class Cursors {

	public static final int DEFAULT_LIMIT = 20;

	public static final int MAX_LIMIT = 100;

	private static final char SEPARATOR = '\u001F';

	private Cursors() {
	}

	public static String encode(String... keyValues) {
		for (String value : keyValues) {
			if (value.indexOf(SEPARATOR) >= 0) {
				throw new IllegalArgumentException("cursor values must not contain the separator");
			}
		}
		String joined = String.join(String.valueOf(SEPARATOR), keyValues);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(joined.getBytes(StandardCharsets.UTF_8));
	}

	/** Decodes a cursor into exactly {@code expectedParts} values, or fails with {@code VALIDATION_FAILED}. */
	public static List<String> decode(String cursor, int expectedParts) {
		try {
			String joined = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
			List<String> parts = List.of(joined.split(String.valueOf(SEPARATOR), -1));
			if (parts.size() != expectedParts) {
				throw invalid();
			}
			return parts;
		}
		catch (IllegalArgumentException ex) {
			throw invalid();
		}
	}

	/** Clamps a requested page size to 1…{@link #MAX_LIMIT}; {@code null} means {@link #DEFAULT_LIMIT}. */
	public static int limit(Integer requested) {
		if (requested == null) {
			return DEFAULT_LIMIT;
		}
		return Math.max(1, Math.min(MAX_LIMIT, requested));
	}

	private static ApiException invalid() {
		return new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
	}

}
