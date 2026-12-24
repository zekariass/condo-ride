package com.condoride.api.platform.events;

import java.util.UUID;

import org.jooq.DSLContext;

import org.springframework.stereotype.Component;

import static com.condoride.jooq.platform.Tables.PROCESSED_EVENTS;

/**
 * Idempotent-consumer guard backed by {@code platform.processed_events}. Call {@link #markProcessed} inside the
 * consumer's transaction; it returns {@code false} if this consumer already handled the event, in which case the
 * consumer must do nothing.
 */
@Component
public class ProcessedEvents {

	private final DSLContext db;

	ProcessedEvents(DSLContext db) {
		this.db = db;
	}

	public boolean markProcessed(String consumer, UUID eventId) {
		return db.insertInto(PROCESSED_EVENTS)
			.set(PROCESSED_EVENTS.CONSUMER, consumer)
			.set(PROCESSED_EVENTS.EVENT_ID, eventId)
			.onConflictDoNothing()
			.execute() == 1;
	}

}
