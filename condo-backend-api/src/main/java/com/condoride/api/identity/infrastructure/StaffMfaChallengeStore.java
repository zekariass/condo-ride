package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.identity.tables.records.StaffMfaChallengesRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.STAFF_MFA_CHALLENGES;

/** The {@code mfaToken} handed out after a correct password; only its SHA-256 is stored. */
@Repository
public class StaffMfaChallengeStore {

	private final DSLContext db;

	StaffMfaChallengeStore(DSLContext db) {
		this.db = db;
	}

	public void insert(UUID id, UUID staffId, String tokenHash, Instant expiresAt, String ip, Instant now) {
		db.insertInto(STAFF_MFA_CHALLENGES)
			.set(STAFF_MFA_CHALLENGES.ID, id)
			.set(STAFF_MFA_CHALLENGES.STAFF_ID, staffId)
			.set(STAFF_MFA_CHALLENGES.TOKEN_HASH, tokenHash)
			.set(STAFF_MFA_CHALLENGES.EXPIRES_AT, expiresAt)
			.set(STAFF_MFA_CHALLENGES.IP, ip)
			.set(STAFF_MFA_CHALLENGES.CREATED_AT, now)
			.execute();
	}

	/** Whose challenge this is, without locking it: the staff row is always locked before the challenge. */
	public Optional<UUID> findStaffId(String tokenHash) {
		return db.select(STAFF_MFA_CHALLENGES.STAFF_ID)
			.from(STAFF_MFA_CHALLENGES)
			.where(STAFF_MFA_CHALLENGES.TOKEN_HASH.eq(tokenHash))
			.fetchOptional(STAFF_MFA_CHALLENGES.STAFF_ID);
	}

	/** Locks the row so concurrent codes are counted one by one. */
	public Optional<StaffMfaChallengesRecord> lockByHash(String tokenHash) {
		return db.selectFrom(STAFF_MFA_CHALLENGES)
			.where(STAFF_MFA_CHALLENGES.TOKEN_HASH.eq(tokenHash))
			.forUpdate()
			.fetchOptional();
	}

	public void setPendingSecret(UUID id, byte[] secretEnc) {
		db.update(STAFF_MFA_CHALLENGES)
			.set(STAFF_MFA_CHALLENGES.PENDING_TOTP_SECRET_ENC, secretEnc)
			.where(STAFF_MFA_CHALLENGES.ID.eq(id))
			.execute();
	}

	/** Records a wrong code; consumes the challenge when no attempts remain. Returns the new attempt count. */
	public int recordWrongCode(UUID id, int maxAttempts, Instant now) {
		StaffMfaChallengesRecord row = db.update(STAFF_MFA_CHALLENGES)
			.set(STAFF_MFA_CHALLENGES.ATTEMPTS, STAFF_MFA_CHALLENGES.ATTEMPTS.plus(1).cast(Short.class))
			.where(STAFF_MFA_CHALLENGES.ID.eq(id))
			.returning(STAFF_MFA_CHALLENGES.ATTEMPTS)
			.fetchOne();
		int attempts = row == null ? maxAttempts : row.getAttempts();
		if (attempts >= maxAttempts) {
			consume(id, now);
		}
		return attempts;
	}

	/** Also clears the pending enrolment secret. */
	public void consume(UUID id, Instant now) {
		db.update(STAFF_MFA_CHALLENGES)
			.set(STAFF_MFA_CHALLENGES.CONSUMED_AT, now)
			.setNull(STAFF_MFA_CHALLENGES.PENDING_TOTP_SECRET_ENC)
			.where(STAFF_MFA_CHALLENGES.ID.eq(id))
			.execute();
	}

	/** Ends half-finished sign-ins, for example after a password or MFA reset. Lock the staff row first. */
	public void consumeAll(UUID staffId, Instant now) {
		db.update(STAFF_MFA_CHALLENGES)
			.set(STAFF_MFA_CHALLENGES.CONSUMED_AT, now)
			.setNull(STAFF_MFA_CHALLENGES.PENDING_TOTP_SECRET_ENC)
			.where(STAFF_MFA_CHALLENGES.STAFF_ID.eq(staffId))
			.and(STAFF_MFA_CHALLENGES.CONSUMED_AT.isNull())
			.execute();
	}

	public int purgeCreatedBefore(Instant cutoff) {
		return db.deleteFrom(STAFF_MFA_CHALLENGES).where(STAFF_MFA_CHALLENGES.CREATED_AT.lt(cutoff)).execute();
	}

}
