package com.condoride.api.notification.application;

import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sends right after the commit instead of at the next round of the job. One round at a time in this instance: messages
 * that are stored meanwhile are taken by one more round, together.
 */
@Component
class DeliveryTrigger {

	private static final Logger log = LoggerFactory.getLogger(DeliveryTrigger.class);

	private final MessageDelivery delivery;

	private final TaskExecutor executor;

	private final NotificationProperties properties;

	private final AtomicInteger waiting = new AtomicInteger();

	DeliveryTrigger(MessageDelivery delivery, @Qualifier("applicationTaskExecutor") TaskExecutor executor,
			NotificationProperties properties) {
		this.delivery = delivery;
		this.executor = executor;
		this.properties = properties;
	}

	void afterCommit() {
		if (!properties.deliverAtOnce()) {
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				wake();
			}
		});
	}

	void wake() {
		if (waiting.getAndIncrement() > 0) {
			return;
		}
		try {
			executor.execute(this::rounds);
		}
		catch (RuntimeException ex) {
			// Shutting down. The message is stored; another instance or the next start sends it.
			waiting.set(0);
			log.warn("Messages wait for the delivery job ({})", ex.getClass().getSimpleName());
		}
	}

	private void rounds() {
		int seen;
		do {
			seen = waiting.get();
			try {
				delivery.run();
			}
			catch (RuntimeException ex) {
				log.error("Could not deliver messages; the delivery job tries again", ex);
			}
		}
		while (waiting.addAndGet(-seen) > 0);
	}

}
