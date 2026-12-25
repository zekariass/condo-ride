package com.condoride.api.platform.web.idempotency;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.jooq.platform.tables.records.IdempotencyRecordsRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.platform.Tables.IDEMPOTENCY_RECORDS;

/**
 * {@code platform.idempotency_records}. Every statement runs in its own short transaction, independent of the
 * handler's transaction, so a stored response survives a handler rollback and a failed request frees its key.
 *
 * <p>Response bodies are stored encrypted: they hold what the caller may see and the database should not, such as the
 * boarding PIN of a new booking.
 */
@Repository
class IdempotencyStore {

	/** Marks an encrypted body; a JSON document never starts like this. */
	private static final String SEALED = "enc:";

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

	private final FieldCipher cipher;

	private final Clock clock;

	IdempotencyStore(DSLContext db, FieldCipher cipher, Clock clock) {
		this.db = db;
		this.cipher = cipher;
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
		return new Replay(existing.getResponseStatus(), existing.getContentType(),
				open(scope, key, existing.getResponseBody()));
	}

	void complete(String scope, String key, int status, String contentType, String body) {
		db.update(IDEMPOTENCY_RECORDS)
			.set(IDEMPOTENCY_RECORDS.RESPONSE_STATUS, status)
			.set(IDEMPOTENCY_RECORDS.CONTENT_TYPE, contentType)
			.set(IDEMPOTENCY_RECORDS.RESPONSE_BODY, seal(scope, key, body))
			.where(IDEMPOTENCY_RECORDS.SCOPE.eq(scope), IDEMPOTENCY_RECORDS.KEY.eq(key))
			.execute();
	}

	private String seal(String scope, String key, String body) {
		return body == null ? null : SEALED + Base64.getEncoder()
			.encodeToString(cipher.encrypt(body.getBytes(StandardCharsets.UTF_8), context(scope, key)));
	}

	/** Rows written before bodies were encrypted live for up to 24 hours after the upgrade and are returned as they are. */
	private String open(String scope, String key, String stored) {
		return stored == null || !stored.startsWith(SEALED) ? stored
				: new String(cipher.decrypt(Base64.getDecoder().decode(stored.substring(SEALED.length())),
						context(scope, key)), StandardCharsets.UTF_8);
	}

	private static String context(String scope, String key) {
		return "platform.idempotency_records.response_body:" + scope + " " + key;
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
