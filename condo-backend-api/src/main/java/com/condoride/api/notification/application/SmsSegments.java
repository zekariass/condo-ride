package com.condoride.api.notification.application;

/** How many messages the operators bill for a text: Ethiopic script holds less than half of what Latin letters do. */
final class SmsSegments {

	private static final String GSM = "@£$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?¡"
			+ "ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§¿abcdefghijklmnopqrstuvwxyzäöñüà";

	private static final String GSM_TWICE = "^{}\\[~]|€";

	private SmsSegments() {
	}

	static int count(String text) {
		int units = 0;
		for (char c : text.toCharArray()) {
			if (GSM.indexOf(c) >= 0) {
				units++;
			}
			else if (GSM_TWICE.indexOf(c) >= 0) {
				units += 2;
			}
			else {
				return segments(text.length(), 70, 67);
			}
		}
		return segments(units, 160, 153);
	}

	private static int segments(int units, int alone, int joined) {
		return units <= alone ? 1 : (units + joined - 1) / joined;
	}

}
