package com.condoride.api.platform.events;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Test listener for {@link OutboxTests}. A top-level component (Boot's test scanning skips classes nested in test
 * classes), so every integration test shares one application context.
 */
@Component
class OutboxProbeListener {

	record ProbeEvent(UUID eventId, String payload) {
	}

	private final List<ProbeEvent> received = new CopyOnWriteArrayList<>();

	private final ProcessedEvents processed;

	OutboxProbeListener(ProcessedEvents processed) {
		this.processed = processed;
	}

	/** A method, not a field: the bean is a transactional proxy, whose fields are not the target's. */
	List<ProbeEvent> received() {
		return received;
	}

	@ApplicationModuleListener
	void on(ProbeEvent event) {
		if (processed.markProcessed("outbox-test", event.eventId())) {
			received.add(event);
		}
	}

}
