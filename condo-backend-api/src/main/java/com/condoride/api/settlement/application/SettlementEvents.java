package com.condoride.api.settlement.application;

import java.time.Instant;
import java.util.UUID;

/** Events of the settlement module, published in the transaction of the change (technical design §11.1). */
public final class SettlementEvents {

	private SettlementEvents() {
	}

	/**
	 * The driver may take cash bookings again, or not any more.
	 *
	 * @param restriction MAX_RIDES, MAX_AMOUNT or BOTH while not eligible, otherwise {@code null}
	 * @param cause what changed it, as in the history: RIDE_COMPLETED, PAYMENT_RECEIVED, OVERRIDE_ENDED, …
	 */
	public record DriverCashEligibilityChanged(UUID eventId, UUID driverId, boolean eligible, String restriction,
			String cause, int unsettledRides, long outstandingMinor, Instant at) {
	}

}
