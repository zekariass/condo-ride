package com.condoride.api.identity.domain;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Ethiopian mobile numbers. Accepts what people type ({@code 0911 234 567}, {@code 911234567},
 * {@code +251 91 123 4567}, {@code 251911234567}) and returns E.164 ({@code +251911234567}). Only mobile ranges are
 * accepted: Ethio Telecom {@code 9x} and Safaricom {@code 7x} (database design §3).
 */
public final class PhoneNumbers {

	private static final Pattern E164 = Pattern.compile("^\\+251[79][0-9]{8}$");

	private PhoneNumbers() {
	}

	public static Optional<String> normalise(String input) {
		if (input == null) {
			return Optional.empty();
		}
		String digits = input.replaceAll("[\\s().-]", "");
		String national;
		if (digits.startsWith("+251")) {
			national = digits.substring(4);
		}
		else if (digits.startsWith("00251")) {
			national = digits.substring(5);
		}
		else if (digits.startsWith("251") && digits.length() == 12) {
			national = digits.substring(3);
		}
		else if (digits.startsWith("0") && digits.length() == 10) {
			national = digits.substring(1);
		}
		else {
			national = digits;
		}
		String e164 = "+251" + national;
		return E164.matcher(e164).matches() ? Optional.of(e164) : Optional.empty();
	}

}
