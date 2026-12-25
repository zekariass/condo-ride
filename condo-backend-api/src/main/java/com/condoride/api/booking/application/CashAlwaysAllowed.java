package com.condoride.api.booking.application;

import java.util.UUID;

import org.springframework.stereotype.Component;

/** Until settlement (M4) knows what drivers owe. */
@Component
class CashAlwaysAllowed implements CashEligibility {

	@Override
	public boolean mayTakeCash(UUID driverId) {
		return true;
	}

}
