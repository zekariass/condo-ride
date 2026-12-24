package com.condoride.api.platform.web;

import java.util.regex.Pattern;

import org.slf4j.MDC;

/** The correlation ID of the current request, propagated to logs, events and provider calls (technical design §24). */
public final class CorrelationId {

	public static final String HEADER = "X-Correlation-Id";

	public static final String MDC_KEY = "correlationId";

	private static final Pattern VALID = Pattern.compile("[A-Za-z0-9._-]{8,64}");

	private CorrelationId() {
	}

	/** The current correlation ID, or {@code null} outside a request. */
	public static String current() {
		return MDC.get(MDC_KEY);
	}

	static boolean isAcceptable(String candidate) {
		return candidate != null && VALID.matcher(candidate).matches();
	}

}
