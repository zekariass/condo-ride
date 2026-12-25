package com.condoride.api.settlement.domain;

/** Reaching either one ends cash bookings (payments document §8.1). */
public record CashLimits(int maxRides, long maxAmountMinor) {

	public CashLimits {
		if (maxRides < 1 || maxAmountMinor < 1) {
			throw new IllegalArgumentException("limits must be above zero");
		}
	}

}
