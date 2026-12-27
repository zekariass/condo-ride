package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.identity.tables.records.OtpChallengesRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.OTP_CHALLENGES;

@Repository
public class OtpChallengeStore {

	private final DSLContext db;

	OtpChallengeStore(DSLContext db) {
		this.db = db;
	}

	public void insert(UUID id, String phoneE164, String purpose, String codeHash, Instant expiresAt, String deviceId,
			String ip, Instant now) {
		db.insertInto(OTP_CHALLENGES)
			.set(OTP_CHALLENGES.ID, id)
			.set(OTP_CHALLENGES.PHONE_E164, phoneE164)
			.set(OTP_CHALLENGES.PURPOSE, purpose)
			.set(OTP_CHALLENGES.CODE_HASH, codeHash)
			.set(OTP_CHALLENGES.EXPIRES_AT, expiresAt)
			.set(OTP_CHALLENGES.DEVICE_ID, deviceId)
			.set(OTP_CHALLENGES.IP, ip)
			.set(OTP_CHALLENGES.CREATED_AT, now)
			.execute();
	}

	/** Locks the challenge row so concurrent guesses are counted one by one. */
	public Optional<OtpChallengesRecord> lock(UUID id) {
		return db.selectFrom(OTP_CHALLENGES).where(OTP_CHALLENGES.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** Records a wrong guess; consumes the challenge when no attempts remain. Returns the new attempt count. */
	public int recordWrongGuess(UUID id, int maxAttempts, Instant now) {
		OtpChallengesRecord row = db.update(OTP_CHALLENGES)
			.set(OTP_CHALLENGES.ATTEMPTS, OTP_CHALLENGES.ATTEMPTS.plus(1).cast(Short.class))
			.where(OTP_CHALLENGES.ID.eq(id))
			.returning(OTP_CHALLENGES.ATTEMPTS)
			.fetchOne();
		int attempts = row == null ? maxAttempts : row.getAttempts();
		if (attempts >= maxAttempts) {
			consume(id, now);
		}
		return attempts;
	}

	public void consume(UUID id, Instant now) {
		db.update(OTP_CHALLENGES).set(OTP_CHALLENGES.CONSUMED_AT, now).where(OTP_CHALLENGES.ID.eq(id)).execute();
	}

	/** Invalidates every other open code for the phone once {@code newest} was sent, so only the newest works. */
	public void consumeOpenExcept(String phoneE164, UUID newest, Instant now) {
		db.update(OTP_CHALLENGES)
			.set(OTP_CHALLENGES.CONSUMED_AT, now)
			.where(OTP_CHALLENGES.PHONE_E164.eq(phoneE164)
				.and(OTP_CHALLENGES.CONSUMED_AT.isNull())
				.and(OTP_CHALLENGES.ID.ne(newest)))
			.execute();
	}

	public int purgeCreatedBefore(Instant cutoff) {
		return db.deleteFrom(OTP_CHALLENGES).where(OTP_CHALLENGES.CREATED_AT.lt(cutoff)).execute();
	}

	public void deleteOf(String phoneE164) {
		db.deleteFrom(OTP_CHALLENGES).where(OTP_CHALLENGES.PHONE_E164.eq(phoneE164)).execute();
	}

}
