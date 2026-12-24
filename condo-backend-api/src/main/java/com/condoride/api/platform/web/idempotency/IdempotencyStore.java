package com.condoride.api.platform.web.idempotency;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.condoride.jooq.platform.tables.records.IdempotencyRecordsRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.platform.Tables.IDEMPOTENCY_RECORDS;

/**
 * {@code platform.idempotency_records}. Every statement runs in its own short transaction, independent of the
 * handler's transaction, so a stored response survives a handler rollback and a failed request frees its key.
 */
@Repository
class IdempotencyStore {

	static final Duration RETENTION = Duration.ofHours(24);

	sealed interface Outcome permits Started, Replay, Mismatch, InProgress {
	}

	record Started() implements Outcome {
	}

	record Replay(int status, String contentType, String body) implements Outcome {
	}

	record Mismatch() implements Outcome {
	}

	record InProgress() implements Outcome {
	}

	private final DSLContext db;

	private final Clock clock;

	IdempotencyStore(DSLContext db, Clock clock) {
		this.db = db;
		this.clock = clock;
	}

	Outcome begin(String scope, String key, String requestHash) {
		Instant now = clock.instant();
		// An expired record no longer protects anything; remove it so the key can start fresh.
		db.deleteFrom(IDEMPOTENCY_RECORDS)
			.where(IDEMPOTENCY_RECORDS.SCOPE.eq(scope), IDEMPOTENCY_RECORDS.KEY.eq(key),
					IDEMPOTENCY_RECORDS.EXPIRES_AT.le(now))
			.execute();
		int inserted = db.insertInto(IDEMPOTENCY_RECORDS)
			.set(IDEMPOTENCY_RECORDS.SCOPE, scope)
			.set(IDEMPOTENCY_RECORDS.KEY, key)
			.set(IDEMPOTENCY_RECORDS.REQUEST_HASH, requestHash)
			.set(IDEMPOTENCY_RECORDS.CREATED_AT, now)
			.set(IDEMPOTENCY_RECORDS.EXPIRES_AT, now.plus(RETENTION))
			.onConflictDoNothing()
			.execute();
		if (inserted == 1) {
			return new Started();
		}
		IdempotencyRecordsRecord existing = db.selectFrom(IDEMPOTENCY_RECORDS)
			.where(IDEMPOTENCY_RECORDS.SCOPE.eq(scope), IDEMPOTENCY_RECORDS.KEY.eq(key))
			.fetchOne();
		if (existing == null) {
			// Removed concurrently (the first request failed); let the caller retry.
			return new InProgress();
		}
		if (!existing.getRequestHash().equals(requestHash)) {
			return new Mismatch();
		}
		if (existing.getResponseStatus() == null) {
			return new InProgress();
		}
		return new Replay(existing.getResponseStatus(), existing.getContentType(), existing.getResponseBody());
	}

	void complete(String scope, String key, int status, String contentType, String body) {
		db.update(IDEMPOTENCY_RECORDS)
			.set(IDEMPOTENCY_RECORDS.RESPONSE_STATUS, status)
			.set(IDEMPOTENCY_RECORDS.CONTENT_TYPE, contentType)
			.set(IDEMPOTENCY_RECORDS.RESPONSE_BODY, body)
			.where(IDEMPOTENCY_RECORDS.SCOPE.eq(scope), IDEMPOTENCY_RECORDS.KEY.eq(key))
			.execute();
	}

	void release(String scope, String key) {
		db.deleteFrom(IDEMPOTENCY_RECORDS)
			.where(IDEMPOTENCY_RECORDS.SCOPE.eq(scope), IDEMPOTENCY_RECORDS.KEY.eq(key))
			.execute();
	}

	int purgeExpired() {
		return db.deleteFrom(IDEMPOTENCY_RECORDS).where(IDEMPOTENCY_RECORDS.EXPIRES_AT.le(clock.instant())).execute();
	}

}
