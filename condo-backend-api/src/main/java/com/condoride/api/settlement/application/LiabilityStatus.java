package com.condoride.api.settlement.application;

/** Technical design §8.5. */
public enum LiabilityStatus {

	OPEN, PARTIALLY_SETTLED, SETTLED,
	/** The ride should not have cost commission. */
	REVERSED,
	/** Nobody expects the rest any more. */
	WRITTEN_OFF

}
