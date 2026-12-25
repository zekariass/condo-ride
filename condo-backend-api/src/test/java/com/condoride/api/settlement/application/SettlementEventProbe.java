package com.condoride.api.settlement.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.condoride.api.settlement.application.SettlementEvents.DriverCashEligibilityChanged;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Receives the settlement module's events through the outbox, like a real consumer. */
@Component
class SettlementEventProbe {

	private final List<DriverCashEligibilityChanged> changes = new CopyOnWriteArrayList<>();

	@ApplicationModuleListener
	void on(DriverCashEligibilityChanged event) {
		changes.add(event);
	}

	List<DriverCashEligibilityChanged> of(UUID driverId) {
		return changes.stream().filter(event -> event.driverId().equals(driverId)).toList();
	}

}
