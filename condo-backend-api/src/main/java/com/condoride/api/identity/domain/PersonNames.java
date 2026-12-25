package com.condoride.api.identity.domain;

/**
 * First and last names as people type them, in any script (Ge'ez, Latin …). Leading and trailing space is removed
 * by Unicode rules, not only ASCII ones: no-break and other space separators and invisible format characters
 * (for example U+200B) count as space. What remains must be 1–60 characters (code points, like the database's
 * {@code char_length}) with at least one visible character, and contain no control, line-separator, private-use,
 * unassigned or invisible formatting characters (zero-width joiner and non-joiner are allowed), and no {@code <} or
 * {@code >}.
 */
public final class PersonNames {

	public static final int MAX_LENGTH = 60;

	private static final int ZERO_WIDTH_NON_JOINER = 0x200C;

	private static final int ZERO_WIDTH_JOINER = 0x200D;

	private PersonNames() {
	}

	/** The name without surrounding space; check it with {@link #problem(String)}. */
	public static String strip(String input) {
		int start = 0;
		int end = input.length();
		while (start < end && isSpace(input.codePointAt(start))) {
			start += Character.charCount(input.codePointAt(start));
		}
		while (end > start && isSpace(input.codePointBefore(end))) {
			end -= Character.charCount(input.codePointBefore(end));
		}
		return input.substring(start, end);
	}

	/** What is wrong with a stripped name, or {@code null} when it is acceptable. */
	public static String problem(String stripped) {
		if (stripped.isEmpty()) {
			return "must not be blank";
		}
		if (stripped.codePointCount(0, stripped.length()) > MAX_LENGTH) {
			return "must be at most " + MAX_LENGTH + " characters";
		}
		boolean forbidden = stripped.codePoints().anyMatch(PersonNames::isForbidden);
		return forbidden ? "must not contain control or invisible characters, < or >" : null;
	}

	/** Space for stripping: whitespace, any Unicode space separator, invisible formatting and control characters. */
	private static boolean isSpace(int codePoint) {
		int type = Character.getType(codePoint);
		return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint) || type == Character.FORMAT
				|| type == Character.CONTROL;
	}

	private static boolean isForbidden(int codePoint) {
		if (codePoint == '<' || codePoint == '>') {
			return true;
		}
		return switch (Character.getType(codePoint)) {
			case Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE,
					Character.PRIVATE_USE, Character.UNASSIGNED ->
				true;
			case Character.FORMAT -> codePoint != ZERO_WIDTH_NON_JOINER && codePoint != ZERO_WIDTH_JOINER;
			default -> false;
		};
	}

}
