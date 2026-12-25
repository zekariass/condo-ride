package com.condoride.api.driver.domain;

import java.text.Normalizer;
import java.util.Locale;

/** Licence and ID numbers as people type them. */
public final class DocumentNumbers {

	public static final int MAX_LENGTH = 40;

	private static final int MIN_SIGNIFICANT = 4;

	private DocumentNumbers() {
	}

	/**
	 * The form that is compared: letters and digits only, upper case, compatibility forms folded, so
	 * {@code "aa-123 456"} and {@code "AA123456"} are the same number.
	 */
	public static String canonical(String typed) {
		return Normalizer.normalize(typed, Normalizer.Form.NFKC)
			.codePoints()
			.filter(Character::isLetterOrDigit)
			.collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
			.toString()
			.toUpperCase(Locale.ROOT);
	}

	/** What is wrong with a typed number, or {@code null}. */
	public static String problem(String typed) {
		if (typed.strip().length() > MAX_LENGTH) {
			return "must be at most " + MAX_LENGTH + " characters";
		}
		if (typed.codePoints().anyMatch(Character::isISOControl) || canonical(typed).length() < MIN_SIGNIFICANT) {
			return "must have at least " + MIN_SIGNIFICANT + " letters or digits";
		}
		return null;
	}

}
