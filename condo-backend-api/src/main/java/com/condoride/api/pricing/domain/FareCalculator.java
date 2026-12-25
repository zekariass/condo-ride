package com.condoride.api.pricing.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * The fare of one seat in santim (technical design §12), in integer arithmetic. The amount is carried exactly, in
 * fractions of a santim, through the distance formula and the directional adjustment and is rounded once, at the end:
 * half-up to the rounding step.
 *
 * <p>Breakdown lines are whole santim. Each line is the change of the exact running amount, cut to whole santim, and
 * the ROUNDING line closes the difference, so the lines always add up to the fare.
 */
public final class FareCalculator {

	public static final String FIXED_FARE = "FIXED_FARE";

	public static final String BASE = "BASE";

	public static final String DISTANCE = "DISTANCE";

	public static final String TIME = "TIME";

	public static final String MINIMUM_FARE = "MINIMUM_FARE";

	public static final String MAXIMUM_FARE = "MAXIMUM_FARE";

	public static final String DIRECTIONAL = "DIRECTIONAL";

	public static final String ROUNDING = "ROUNDING";

	/** Parts per santim: a common multiple of 1,000 m, 60 s and, applied after either, 10,000 basis points. */
	private static final long SCALE = 30_000_000;

	private static final long PER_METRE = SCALE / 1_000;

	private static final long PER_SECOND = SCALE / 60;

	private static final long BPS = 10_000;

	private FareCalculator() {
	}

	/** A fare table entry. {@code adjustment} may be {@code null}. */
	public static Fare fixed(long fareMinor, long stepMinor, Adjustment adjustment) {
		Running running = new Running();
		running.moveTo(FIXED_FARE, scaled(fareMinor));
		return running.finish(stepMinor, adjustment);
	}

	/** {@code max(min, base + perKm·km + perMin·min)}, capped at the maximum. {@code adjustment} may be {@code null}. */
	public static Fare byDistance(DistanceRates rates, int distanceM, int durationS, Adjustment adjustment) {
		Running running = new Running();
		running.moveTo(BASE, scaled(rates.baseMinor()));
		running.add(DISTANCE, Math.multiplyExact(Math.multiplyExact(rates.perKmMinor(), (long) distanceM), PER_METRE));
		running.add(TIME, Math.multiplyExact(Math.multiplyExact(rates.perMinuteMinor(), (long) durationS), PER_SECOND));
		if (running.exact < scaled(rates.minFareMinor())) {
			running.moveTo(MINIMUM_FARE, scaled(rates.minFareMinor()));
		}
		if (running.exact > scaled(rates.maxFareMinor())) {
			running.moveTo(MAXIMUM_FARE, scaled(rates.maxFareMinor()));
		}
		return running.finish(rates.stepMinor(), adjustment);
	}

	private static long scaled(long minor) {
		return Math.multiplyExact(minor, SCALE);
	}

	public record DistanceRates(long baseMinor, long perKmMinor, long perMinuteMinor, long minFareMinor,
			long maxFareMinor, long stepMinor) {
	}

	/**
	 * What a directional rule does to the fare: a percentage, then a fixed amount, then its own limits.
	 *
	 * @param minFareMinor {@code null} for no minimum
	 * @param maxFareMinor {@code null} for no maximum
	 */
	public record Adjustment(int bps, long fixedMinor, Long minFareMinor, Long maxFareMinor) {
	}

	/** @param lines without zero amounts; they add up to {@code fareMinor} */
	public record Fare(long fareMinor, List<Part> lines) {

		public Fare {
			lines = List.copyOf(lines);
		}

	}

	public record Part(String code, long amountMinor) {
	}

	private static final class Running {

		private final List<Part> lines = new ArrayList<>();

		private long exact;

		private long shown;

		void add(String code, long amount) {
			moveTo(code, Math.addExact(exact, amount));
		}

		void moveTo(String code, long amount) {
			exact = amount;
			show(code, Math.floorDiv(amount, SCALE));
		}

		Fare finish(long step, Adjustment adjustment) {
			if (adjustment != null) {
				moveTo(DIRECTIONAL, adjusted(step, adjustment));
			}
			long unit = scaled(step);
			long steps = exact / unit;
			if (exact % unit >= unit - exact % unit) {
				steps++;
			}
			long fare = Math.multiplyExact(steps, step);
			show(ROUNDING, fare);
			return new Fare(fare, lines);
		}

		/** The limits are first moved inwards to the step, so that rounding cannot cross them. */
		private long adjusted(long step, Adjustment adjustment) {
			long amount = Math.multiplyExact(exact / BPS, BPS + adjustment.bps());
			amount = Math.addExact(amount, scaled(adjustment.fixedMinor()));
			if (adjustment.minFareMinor() != null) {
				amount = Math.max(amount, scaled(Math.ceilDiv(adjustment.minFareMinor(), step) * step));
			}
			if (adjustment.maxFareMinor() != null) {
				amount = Math.min(amount, scaled(adjustment.maxFareMinor() / step * step));
			}
			return Math.max(amount, 0);
		}

		private void show(String code, long amount) {
			if (amount != shown) {
				lines.add(new Part(code, amount - shown));
				shown = amount;
			}
		}

	}

}
