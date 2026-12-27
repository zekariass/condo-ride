package com.condoride.api.platform.privacy;

import io.swagger.v3.oas.annotations.media.Schema;

/** Why an account cannot be closed yet. */
@Schema(name = "OpenBusiness", enumAsRef = true)
public enum OpenBusiness {

	/** The person calls for help, and the safety desk has not closed it. */
	CALL_FOR_HELP,
	/** Seats are booked or asked for. */
	BOOKED_RIDES,
	/** As a driver: rides that are published or on their way. */
	PLANNED_RIDES,
	/** As a driver: commission for cash fares. */
	COMMISSION_OWED,
	/** As a driver: prepaid balance or earnings that have not been paid out. */
	MONEY_HELD

}
