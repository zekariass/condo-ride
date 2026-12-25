package com.condoride.api.settlement.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.platform.money.Money;

/**
 * What finance staff can do to a driver's account, after two people agreed (payments document §11). Each call takes
 * part in the caller's transaction and happens once per approval: repeating it with the same approval changes nothing.
 */
public interface DriverAccounts {

	/** Pays the oldest commission first; what is left becomes prepaid balance. */
	void settleManually(Decision decision, UUID driverId, Money amount);

	/** The ride should not have cost commission. What was already paid for it becomes prepaid balance. */
	void reverse(Decision decision, UUID liabilityId);

	/** Nobody expects the rest of this commission any more. */
	void writeOff(Decision decision, UUID liabilityId);

	/** @param until cash is allowed whatever is owed; {@code null} ends an override now */
	void override(Decision decision, UUID driverId, Instant until);

	/**
	 * @param driverId {@code null}: the general limits, for everybody without limits of their own
	 * @param limits {@code null}: this driver goes back to the general limits
	 */
	void setLimits(Decision decision, UUID driverId, Limits limits);

	/** @param reason for the history; no names or numbers of people */
	record Decision(UUID approvalId, UUID requestedBy, UUID approvedBy, String reason) {
	}

	record Limits(int maxRides, Money maxOutstanding) {
	}

}
