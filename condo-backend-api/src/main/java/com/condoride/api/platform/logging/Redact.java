package com.condoride.api.platform.logging;

/**
 * Masks personal data before it reaches a log line or an error message.
 * Logs must never contain OTPs, tokens, full phone numbers, ID or payout account numbers (technical design §24).
 */
public final class Redact {

	private Redact() {
	}

	/** {@code +251911234567} becomes {@code +2519******67}. */
	public static String phone(String phone) {
		if (phone == null || phone.isBlank()) {
			return "";
		}
		String trimmed = phone.strip();
		int keepStart = trimmed.startsWith("+") ? Math.min(5, trimmed.length()) : Math.min(2, trimmed.length());
		int keepEnd = Math.min(2, Math.max(0, trimmed.length() - keepStart));
		int masked = trimmed.length() - keepStart - keepEnd;
		return trimmed.substring(0, keepStart) + "*".repeat(Math.max(masked, 0))
				+ trimmed.substring(trimmed.length() - keepEnd);
	}

	/** {@code hana.bekele@condoride.et} becomes {@code h***@condoride.et}; anything without an {@code @} is masked. */
	public static String email(String email) {
		if (email == null || email.isBlank()) {
			return "";
		}
		String trimmed = email.strip();
		int at = trimmed.lastIndexOf('@');
		if (at < 1 || at == trimmed.length() - 1) {
			return "***";
		}
		return trimmed.charAt(0) + "***" + trimmed.substring(at);
	}

	/** Keeps only the last four characters of an account, licence or ID number. */
	public static String lastFour(String value) {
		if (value == null || value.isBlank()) {
			return "";
		}
		String trimmed = value.strip();
		if (trimmed.length() <= 4) {
			return "*".repeat(trimmed.length());
		}
		return "*".repeat(trimmed.length() - 4) + trimmed.substring(trimmed.length() - 4);
	}

	/** Secrets (OTPs, tokens, passwords) are never shown, not even partially. */
	public static String secret(String ignored) {
		return "[REDACTED]";
	}

}
