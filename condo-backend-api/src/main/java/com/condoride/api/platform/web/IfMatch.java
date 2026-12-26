package com.condoride.api.platform.web;

import java.util.HashSet;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.regex.Pattern;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

/** {@code If-Match} for resources whose entity tag is their version (API specification §1.6). */
public final class IfMatch {

	private static final Pattern VERSION = Pattern.compile("^[0-9]{1,9}$");

	private IfMatch() {
	}

	/**
	 * {@code If-Match} (RFC 9110 §13.1.1) against {@code ETag: "<version>"}: {@code *} matches any version; otherwise
	 * a comma-separated list of entity tags, compared strongly, so a weak tag ({@code W/"3"}) never matches.
	 * {@code null} when the header is absent. A malformed header is {@code PRECONDITION_FAILED}.
	 */
	public static IntPredicate versions(String header) {
		if (header == null || header.isBlank()) {
			return null;
		}
		Set<Integer> versions = new HashSet<>();
		int i = 0;
		while (i < header.length()) {
			char c = header.charAt(i);
			if (c == ' ' || c == '\t' || c == ',') {
				i++;
				continue;
			}
			if (c == '*') {
				return version -> true;
			}
			boolean weak = header.startsWith("W/", i);
			int open = weak ? i + 2 : i;
			int close = open < header.length() && header.charAt(open) == '"' ? header.indexOf('"', open + 1) : -1;
			if (close < 0) {
				throw new ApiException(ErrorCode.PRECONDITION_FAILED);
			}
			String tag = header.substring(open + 1, close);
			if (!weak && VERSION.matcher(tag).matches()) {
				versions.add(Integer.valueOf(tag));
			}
			i = close + 1;
		}
		return versions::contains;
	}

}
