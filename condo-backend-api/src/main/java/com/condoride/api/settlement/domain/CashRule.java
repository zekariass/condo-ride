package com.condoride.api.settlement.domain;

import java.time.Instant;

/** Whether a driver may take cash (payments document §8.1). Always asked with the current time: an override just ends. */
public final class CashRule {

	private CashRule() {
	}

	/** @param overrideUntil excluded; {@code null} without an override */
	public static Verdict judge(int unsettledRides, long outstandingMinor, CashLimits limits, Instant overrideUntil,
			int warningAtPercent, Instant now) {
		boolean rides = unsettledRides >= limits.maxRides();
		boolean amount = outstandingMinor >= limits.maxAmountMinor();
		boolean overridden = overrideUntil != null && now.isBefore(overrideUntil);
		boolean warning = Math.multiplyExact(unsettledRides, 100L) >= (long) warningAtPercent * limits.maxRides()
				|| Math.multiplyExact(outstandingMinor, 100L) >= Math.multiplyExact(warningAtPercent,
						limits.maxAmountMinor());
		Restriction restriction = overridden || !rides && !amount ? null
				: rides && amount ? Restriction.BOTH : rides ? Restriction.MAX_RIDES : Restriction.MAX_AMOUNT;
		return new Verdict(restriction, warning, overridden ? overrideUntil : null);
	}

	public enum Restriction {

		MAX_RIDES, MAX_AMOUNT, BOTH

	}

	/**
	 * @param restriction {@code null} while cash is allowed
	 * @param warning a limit is near or reached, also while an override is in force
	 * @param overrideUntil only while it is in force
	 */
	public record Verdict(Restriction restriction, boolean warning, Instant overrideUntil) {

		public boolean eligible() {
			return restriction == null;
		}

	}

}
