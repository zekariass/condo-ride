package com.condoride.api.admin.application;

import java.util.List;

/**
 * A group of numbers that staff change in the console (technical design §22). The module that works with them declares
 * one bean, with the values of application.yaml as the usual ones, and asks {@link Rules} for what counts now.
 *
 * @param key stored with every change: never rename it
 * @param usualVersion of the values in application.yaml
 */
public record Rule(String key, int usualVersion, List<Field> fields) {

	public Rule {
		if (!key.matches("[a-z][a-z_]*") || fields.isEmpty()) {
			throw new IllegalArgumentException("a rule needs a key and fields: " + key);
		}
		fields = List.copyOf(fields);
	}

	/**
	 * One whole number; a {@code SWITCH} is 0 or 1.
	 *
	 * @param usual counts until somebody changes the rule
	 * @param min with {@code max}: what the console may set. Where the terms of use promise something, one of the two is
	 * the usual value, so that a change can only be kinder than the terms
	 */
	public record Field(String name, Unit unit, int usual, int min, int max) {

		public Field {
			if (min > max || usual < min || usual > max) {
				throw new IllegalArgumentException("%s: %d is not between %d and %d".formatted(name, usual, min, max));
			}
		}

		public static Field onOff(String name, boolean usual) {
			return new Field(name, Unit.SWITCH, usual ? 1 : 0, 0, 1);
		}

	}

	public enum Unit {

		MINUTES, SECONDS, PERCENT, POINTS, SWITCH, BIRR, METRES, PICKUPS

	}

}
