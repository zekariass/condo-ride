package com.condoride.api.settlement.application.finance;

/**
 * The types and payload members of the requests finance makes. Requests stay open for days, so an old name must keep
 * working when one is changed.
 */
final class FinancePayload {

	static final String MANUAL_SETTLEMENT = "MANUAL_SETTLEMENT";

	static final String LIABILITY_REVERSAL = "LIABILITY_REVERSAL";

	static final String LIABILITY_WRITE_OFF = "LIABILITY_WRITE_OFF";

	static final String CASH_OVERRIDE = "CASH_OVERRIDE";

	static final String CASH_LIMITS = "CASH_LIMITS";

	static final String REFUND_SENT = "REFUND_SENT";

	/** In every request about one driver, also when its target is a liability. */
	static final String DRIVER_ID = "driverId";

	/** "true" in a request that changes the limits of everybody. */
	static final String GENERAL_LIMITS = "generalLimits";

	static final String AMOUNT_MINOR = "amountMinor";

	/**
	 * With {@link #REFERENCE} also in the unique indexes {@code approval_requests_transfer_key} and
	 * {@code approval_requests_refund_transfer_key}.
	 */
	static final String METHOD = "method";

	static final String REFERENCE = "reference";

	static final String SENT_ON = "sentOn";

	static final String UNTIL = "until";

	static final String MAX_RIDES = "maxRides";

	static final String MAX_AMOUNT_MINOR = "maxAmountMinor";

	static final String TARGET_DRIVER = "DRIVER";

	static final String TARGET_LIABILITY = "LIABILITY";

	static final String TARGET_GENERAL = "GENERAL";

	static final String TARGET_REFUND = "REFUND";

	private FinancePayload() {
	}

}
