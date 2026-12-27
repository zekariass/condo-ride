package com.condoride.api.identity.infrastructure;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.identity.tables.RefreshTokens;
import com.condoride.jooq.identity.tables.records.RefreshTokensRecord;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.identity.Tables.REFRESH_TOKENS;

@Repository
public class RefreshTokenStore {

	private final DSLContext db;

	RefreshTokenStore(DSLContext db) {
		this.db = db;
	}

	public void insert(UUID id, UUID userId, UUID familyId, String tokenHash, String deviceId, Instant expiresAt,
			Instant now) {
		db.insertInto(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.ID, id)
			.set(REFRESH_TOKENS.USER_ID, userId)
			.set(REFRESH_TOKENS.FAMILY_ID, familyId)
			.set(REFRESH_TOKENS.TOKEN_HASH, tokenHash)
			.set(REFRESH_TOKENS.DEVICE_ID, deviceId)
			.set(REFRESH_TOKENS.EXPIRES_AT, expiresAt)
			.set(REFRESH_TOKENS.CREATED_AT, now)
			.execute();
	}

	public Optional<RefreshTokensRecord> lockByHash(String tokenHash) {
		return db.selectFrom(REFRESH_TOKENS).where(REFRESH_TOKENS.TOKEN_HASH.eq(tokenHash)).forUpdate().fetchOptional();
	}

	public Optional<RefreshTokensRecord> lock(UUID id) {
		return db.selectFrom(REFRESH_TOKENS).where(REFRESH_TOKENS.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** The token was exchanged for {@code replacedBy}. */
	public void markRotated(UUID id, UUID replacedBy, Instant now) {
		db.update(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.ROTATED_AT, now)
			.set(REFRESH_TOKENS.REPLACED_BY, replacedBy)
			.where(REFRESH_TOKENS.ID.eq(id))
			.execute();
	}

	/** A retried rotation: the token now points at the newest replacement; {@code rotated_at} keeps the first one. */
	public void repoint(UUID id, UUID replacedBy) {
		db.update(REFRESH_TOKENS).set(REFRESH_TOKENS.REPLACED_BY, replacedBy).where(REFRESH_TOKENS.ID.eq(id)).execute();
	}

	public void revoke(UUID id, Instant now) {
		db.update(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.REVOKED_AT, now)
			.where(REFRESH_TOKENS.ID.eq(id).and(REFRESH_TOKENS.REVOKED_AT.isNull()))
			.execute();
	}

	public int revokeFamily(UUID familyId, Instant now) {
		return db.update(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.REVOKED_AT, now)
			.where(REFRESH_TOKENS.FAMILY_ID.eq(familyId).and(REFRESH_TOKENS.REVOKED_AT.isNull()))
			.execute();
	}

	/** A new sign-in on a device replaces whatever session that device had. */
	public int revokeForDevice(UUID userId, String deviceId, Instant now) {
		return db.update(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.REVOKED_AT, now)
			.where(REFRESH_TOKENS.USER_ID.eq(userId)
				.and(REFRESH_TOKENS.DEVICE_ID.eq(deviceId))
				.and(REFRESH_TOKENS.REVOKED_AT.isNull()))
			.execute();
	}

	/**
	 * Deletes every family whose tokens all expired before {@code cutoff}. Rotated and revoked tokens of a family
	 * that is still alive are kept, because reuse detection needs them.
	 */
	public int purgeFamiliesExpiredBefore(Instant cutoff) {
		RefreshTokens other = REFRESH_TOKENS.as("other");
		return db.deleteFrom(REFRESH_TOKENS)
			.where(REFRESH_TOKENS.EXPIRES_AT.lt(cutoff))
			.andNotExists(db.selectOne()
				.from(other)
				.where(other.FAMILY_ID.eq(REFRESH_TOKENS.FAMILY_ID))
				.and(other.EXPIRES_AT.ge(cutoff)))
			.execute();
	}

	public void revokeAll(UUID userId, Instant now) {
		db.update(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.REVOKED_AT, now)
			.where(REFRESH_TOKENS.USER_ID.eq(userId).and(REFRESH_TOKENS.REVOKED_AT.isNull()))
			.execute();
	}

	public void deleteOf(UUID userId) {
		db.deleteFrom(REFRESH_TOKENS).where(REFRESH_TOKENS.USER_ID.eq(userId)).execute();
	}

}
