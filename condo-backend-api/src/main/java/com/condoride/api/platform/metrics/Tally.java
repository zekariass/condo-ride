package com.condoride.api.platform.metrics;

import io.micrometer.core.instrument.MeterRegistry;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Counts what happens, for the monitoring (technical design §24). Labels are codes from a short list of ours: never an id, a
 * name, a phone number, a place or a text, because the numbers leave the API and each new value is a series of its own.
 */
@Component
public class Tally {

	private final MeterRegistry registry;

	public Tally(MeterRegistry registry) {
		this.registry = registry;
	}

	/**
	 * Shows zero until the first one happens. Prometheus sees only what is added between two readings, so without this the
	 * first of each kind after a start would be missing from every chart and alert.
	 */
	public void startAtZero(String name, String... labels) {
		registry.counter(name, labels);
	}

	/**
	 * Within a transaction it counts once that has committed, and not at all when it rolls back.
	 *
	 * @param labels name, value, name, value …
	 */
	public void count(String name, String... labels) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()
				|| !TransactionSynchronizationManager.isSynchronizationActive()) {
			registry.counter(name, labels).increment();
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				registry.counter(name, labels).increment();
			}
		});
	}

}
