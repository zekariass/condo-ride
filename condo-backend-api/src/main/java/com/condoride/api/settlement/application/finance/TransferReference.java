package com.condoride.api.settlement.application.finance;

import java.util.Locale;
import java.util.regex.Pattern;

import com.condoride.api.platform.web.problem.FieldErrors;

/** The number that a bank or telebirr gives a transfer, in the one form in which it is stored and compared. */
final class TransferReference {

	private static final Pattern ALLOWED = Pattern.compile("[A-Z0-9/._#-]{3,64}");

	private TransferReference() {
	}

	/** Adds to the errors when it cannot be one. @return in capitals and without spaces */
	static String normalise(FieldErrors errors, String typed) {
		String reference = typed.replaceAll("[\\s\\p{Z}]", "").toUpperCase(Locale.ROOT);
		if (!ALLOWED.matcher(reference).matches()) {
			errors.add("reference", "must be 3 to 64 letters, digits or / . _ # -");
		}
		return reference;
	}

}
