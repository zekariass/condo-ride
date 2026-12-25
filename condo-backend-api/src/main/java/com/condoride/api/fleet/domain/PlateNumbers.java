package com.condoride.api.fleet.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * One spelling per plate, so that the same plate typed with other case, spaces, separators or digits is still a
 * duplicate: compatibility forms folded (full-width letters and digits), upper case, no spaces or punctuation,
 * Latin digits, and the two-letter Latin code for a region written in Amharic.
 */
public final class PlateNumbers {

	private static final Pattern IGNORED = Pattern.compile("[\\s\\p{Z}\\p{P}\\p{Cf}]+");

	private static final Pattern CODE = Pattern.compile("^[A-Z0-9ሀ-ፚ]{1,3}$");

	private static final Pattern REGION = Pattern.compile("^[A-Zሀ-ፚ]{1,4}$");

	private static final Pattern NUMBER = Pattern.compile("^(?=.*[0-9])[A-Z0-9ሀ-ፚ]{3,8}$");

	/** Amharic abbreviations printed next to the Latin region code. Others are kept as typed. */
	private static final Map<String, String> REGIONS = Map.of("አአ", "AA", "አማ", "AM", "ኦሮ", "OR", "ትግ", "TG", "ድሬ", "DR",
			"አፋ", "AF", "ሶማ", "SM", "ሐረ", "HR", "ኢት", "ET");

	private PlateNumbers() {
	}

	/** Never {@code null}; check the result with {@link #validCode}, {@link #validRegion} or {@link #validNumber}. */
	public static String normalise(String raw) {
		String folded = Normalizer.normalize(raw, Normalizer.Form.NFKC);
		return latinDigits(IGNORED.matcher(folded).replaceAll("")).toUpperCase(Locale.ROOT);
	}

	public static String normaliseRegion(String raw) {
		String region = normalise(raw);
		return REGIONS.getOrDefault(region, region);
	}

	/** A search text such as "3 አአ 12-345" in the form {@code code + region + number} is stored in. */
	public static String searchKey(String query) {
		StringBuilder key = new StringBuilder();
		for (String part : query.strip().split("[\\s\\p{P}]+")) {
			key.append(normaliseRegion(part));
		}
		return key.toString();
	}

	public static boolean validCode(String normalised) {
		return CODE.matcher(normalised).matches();
	}

	public static boolean validRegion(String normalised) {
		return REGION.matcher(normalised).matches();
	}

	public static boolean validNumber(String normalised) {
		return NUMBER.matcher(normalised).matches();
	}

	/** Any decimal digit becomes 0–9, and each run of Ethiopic numerals (፩ … ፼) the number it stands for. */
	private static String latinDigits(String text) {
		StringBuilder out = new StringBuilder(text.length());
		int i = 0;
		while (i < text.length()) {
			char c = text.charAt(i);
			if (isEthiopicNumeral(c)) {
				int start = i;
				while (i < text.length() && isEthiopicNumeral(text.charAt(i))) {
					i++;
				}
				appendEthiopic(text.substring(start, i), out);
				continue;
			}
			out.append(Character.isDigit(c) ? (char) ('0' + Character.digit(c, 10)) : c);
			i++;
		}
		return out.toString();
	}

	private static boolean isEthiopicNumeral(char c) {
		return c >= '\u1369' && c <= '\u137C';
	}

	/**
	 * ፩–፱ alone are read digit by digit (፩፪፫ = 123, the way a plate is copied); with tens, ፻ or ፼ the run is one
	 * number (፲፪ = 12, ፪፻፭ = 205).
	 */
	private static void appendEthiopic(String run, StringBuilder out) {
		if (run.chars().allMatch(c -> c <= '\u1371')) {
			run.chars().forEach(c -> out.append(c - '\u1368'));
			return;
		}
		long total = 0;
		long hundreds = 0;
		long rest = 0;
		for (char c : run.toCharArray()) {
			if (c == '\u137C') {
				total = Math.max(1, total + hundreds + rest) * 10_000;
				hundreds = 0;
				rest = 0;
			}
			else if (c == '\u137B') {
				hundreds += Math.max(1, rest) * 100;
				rest = 0;
			}
			else {
				rest += c <= '\u1371' ? c - '\u1368' : (c - '\u1371') * 10L;
			}
		}
		out.append(total + hundreds + rest);
	}

}
