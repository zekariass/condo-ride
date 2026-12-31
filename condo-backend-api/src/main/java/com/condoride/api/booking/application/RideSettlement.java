package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;

/**
 * Turns a completed ride into earnings and commission (payments document §8.3). Settlement implements it, without
 * booking depending on that module. Called once per ride, inside the transaction that completes it and with the ride
 * locked: if it fails, the ride is not completed.
 */
public interface RideSettlement {

	Settled settle(CompletedRide ride);

	/** @param bookings everybody who was carried; no-shows and cancelled bookings are left out */
	record CompletedRide(UUID rideId, UUID driverId, Instant completedAt, int seatsOffered, List<Carried> bookings) {
	}

	/**
	 * @param pickupSurcharge paid on top of the fare, all of it the driver's
	 * @param commission from the booking's snapshot, never calculated again
	 */
	record Carried(UUID bookingId, int seats, Paid paid, Money fare, Money pickupSurcharge, Money commission) {
	}

	enum Paid {

		CASH, DIGITAL, NOT_PAID

	}

	/**
	 * @param waived commission that a free journey took off
	 * @param owedForThisRide after that and what the prepaid balance paid at once
	 */
	record Settled(Money waived, Money owedForThisRide, Money paidFromPrepaid, Money totalOwed, CashStanding standing) {
	}

	/** @param reason MAX_RIDES, MAX_AMOUNT or BOTH while not eligible, otherwise {@code null} */
	record CashStanding(boolean eligible, boolean warning, int unsettledRides, int maxRides, Money outstanding,
			Money maxOutstanding, int warningAtPercent, Instant overrideUntil, String reason) {
	}

}
