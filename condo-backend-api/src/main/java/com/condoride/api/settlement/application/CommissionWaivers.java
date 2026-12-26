package com.condoride.api.settlement.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.platform.money.Money;

/**
 * Journeys without commission that a driver has earned (payments document §8.3, step 3). The reward module implements
 * it, so that settlement does not depend on that module.
 */
public interface CommissionWaivers {

	/**
	 * Uses one free journey of the driver for this ride, if there is one. Called at most once per ride, inside the
	 * transaction that settles it and with the driver's position locked.
	 *
	 * @param commission of the whole ride, above zero
	 * @return how much of it is not owed; zero without a free journey
	 */
	Money waive(UUID driverId, UUID rideId, Money commission, Instant completedAt);

}
