package com.condoride.api.driver;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import com.condoride.api.driver.application.DriverEvents.DocumentExpired;
import com.condoride.api.driver.application.DriverEvents.DocumentExpiring;
import com.condoride.api.driver.application.DriverEvents.DocumentReviewed;
import com.condoride.api.driver.application.DriverEvents.DriverStatusChanged;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/** Receives the driver module's events through the outbox, like a real consumer. */
@Component
class DriverEventProbe {

	private final List<Object> received = new CopyOnWriteArrayList<>();

	List<Object> received() {
		return received;
	}

	@ApplicationModuleListener
	void on(DriverStatusChanged event) {
		received.add(event);
	}

	@ApplicationModuleListener
	void on(DocumentReviewed event) {
		received.add(event);
	}

	@ApplicationModuleListener
	void on(DocumentExpired event) {
		received.add(event);
	}

	@ApplicationModuleListener
	void on(DocumentExpiring event) {
		received.add(event);
	}

}
