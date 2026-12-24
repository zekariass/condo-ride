package com.condoride.api.platform.events;

import java.time.Duration;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.jooq.platform.Tables.EVENT_PUBLICATION;
import static org.assertj.core.api.Assertions.assertThat;

/** Events published in a transaction are stored in platform.event_publication and delivered after commit. */
@IntegrationTest
class OutboxTests {

	@Autowired
	ApplicationEventPublisher events;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	OutboxProbeListener listener;

	@Autowired
	ProcessedEvents processed;

	@Autowired
	DSLContext db;

	@Test
	void committedEventsAreDeliveredAndTheirPublicationCompleted() throws InterruptedException {
		OutboxProbeListener.ProbeEvent event = new OutboxProbeListener.ProbeEvent(UUID.randomUUID(), "committed");
		tx.executeWithoutResult(status -> events.publishEvent(event));

		awaitUntil(() -> listener.received().contains(event));
		awaitUntil(() -> db.fetchCount(EVENT_PUBLICATION,
				EVENT_PUBLICATION.SERIALIZED_EVENT.contains(event.eventId().toString())) == 0);
	}

	@Test
	void rolledBackEventsAreNeverDelivered() throws InterruptedException {
		OutboxProbeListener.ProbeEvent event = new OutboxProbeListener.ProbeEvent(UUID.randomUUID(), "rolled back");
		tx.executeWithoutResult(status -> {
			events.publishEvent(event);
			status.setRollbackOnly();
		});
		Thread.sleep(500);
		assertThat(listener.received()).doesNotContain(event);
		assertThat(db.fetchCount(EVENT_PUBLICATION,
				EVENT_PUBLICATION.SERIALIZED_EVENT.contains(event.eventId().toString()))).isZero();
	}

	@Test
	void consumersSeeEachEventOnlyOnce() {
		UUID eventId = UUID.randomUUID();
		assertThat(processed.markProcessed("dedupe-test", eventId)).isTrue();
		assertThat(processed.markProcessed("dedupe-test", eventId)).isFalse();
		assertThat(processed.markProcessed("another-consumer", eventId)).isTrue();
	}

	private static void awaitUntil(java.util.function.BooleanSupplier condition) throws InterruptedException {
		long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (!condition.getAsBoolean()) {
			if (System.nanoTime() > deadline) {
				throw new AssertionError("condition not met within 10 s");
			}
			Thread.sleep(50);
		}
	}

}
