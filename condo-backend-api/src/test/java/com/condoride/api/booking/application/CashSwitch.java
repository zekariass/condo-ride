package com.condoride.api.booking.application;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** Stands in for settlement (M4): refuses cash for the drivers a test names. */
@Primary
@Component
class CashSwitch implements CashEligibility {

	private final Set<UUID> blocked = ConcurrentHashMap.newKeySet();

	void block(UUID driverId) {
		blocked.add(driverId);
	}

	@Override
	public boolean mayTakeCash(UUID driverId) {
		return !blocked.contains(driverId);
	}

}
