package com.condoride.api.notification;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.jooq.DSLContext;

import static org.assertj.core.api.Assertions.assertThat;

/** What the modules' listeners have told a user, for the tests of those modules. */
public final class StoredMessages {

	private final DSLContext db;

	public StoredMessages(DSLContext db) {
		this.db = db;
	}

	/** Types in the order they were stored, once every listener that writes messages is done. */
	public List<String> to(UUID userId) throws InterruptedException {
		awaitListeners();
		return db.resultQuery("SELECT type FROM notification.messages WHERE user_id = ? ORDER BY created_at, id", userId)
			.fetch(0, String.class);
	}

	/** Also before a test deletes what listeners may still be reading: one that fails stays unfinished for all tests. */
	public void awaitListeners() throws InterruptedException {
		long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		List<String> open;
		while (!(open = unfinished()).isEmpty()) {
			assertThat(System.nanoTime()).as("listeners are done within 10 s: %s", open).isLessThan(deadline);
			Thread.sleep(50);
		}
	}

	private List<String> unfinished() {
		return db.fetch("SELECT listener_id || ' since ' || publication_date || ' for ' || serialized_event "
				+ "FROM platform.event_publication WHERE listener_id ~ '(Notices|Listener)'").getValues(0, String.class);
	}

	public String params(UUID userId, String type) {
		return db.resultQuery("SELECT params::text FROM notification.messages WHERE user_id = ? AND type = ?", userId, type)
			.fetchOne(0, String.class);
	}

	public String target(UUID userId, String type) {
		return db.resultQuery("SELECT target->>'kind' || ' ' || (target->>'id') FROM notification.messages "
				+ "WHERE user_id = ? AND type = ?", userId, type).fetchOne(0, String.class);
	}

}
