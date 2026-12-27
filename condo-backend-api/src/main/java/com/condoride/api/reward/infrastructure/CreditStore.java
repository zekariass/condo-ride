package com.condoride.api.reward.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.reward.infrastructure.ProgrammeStore.Position;
import com.condoride.jooq.reward.tables.records.CreditsRecord;
import com.condoride.jooq.reward.tables.records.ReferralsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.reward.Tables.CREDITS;
import static com.condoride.jooq.reward.Tables.REFERRALS;
import static com.condoride.jooq.reward.Tables.REFERRAL_CODES;

/** Ride credit of passengers, invitation codes and who was invited by whom. */
@Repository
public class CreditStore {

	private static final Condition ACTIVE = CREDITS.STATUS.eq(DSL.inline("ACTIVE"));

	private static final Condition PENDING = REFERRALS.STATUS.eq(DSL.inline("PENDING"));

	private final DSLContext db;

	CreditStore(DSLContext db) {
		this.db = db;
	}

	// ------------------------------------------------------------------------------------------------ credit

	public void insert(CreditsRecord credit) {
		db.insertInto(CREDITS).set(credit).execute();
	}

	public boolean exists(UUID userId, String source, UUID sourceRef) {
		return db.fetchExists(CREDITS,
				CREDITS.USER_ID.eq(userId).and(CREDITS.SOURCE.eq(source)).and(CREDITS.SOURCE_REF.eq(sourceRef)));
	}

	public Optional<CreditsRecord> find(UUID id) {
		return db.selectFrom(CREDITS).where(CREDITS.ID.eq(id)).fetchOptional();
	}

	public Optional<CreditsRecord> lock(UUID id) {
		return db.selectFrom(CREDITS).where(CREDITS.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** In id order, so that two transactions cannot wait for each other. */
	public List<CreditsRecord> lockActive(UUID userId) {
		return db.selectFrom(CREDITS).where(CREDITS.USER_ID.eq(userId)).and(ACTIVE).orderBy(CREDITS.ID).forUpdate().fetch();
	}

	public void close(UUID id, String status, Instant now) {
		db.update(CREDITS)
			.set(CREDITS.STATUS, status)
			.set(CREDITS.REMAINING_MINOR, 0L)
			.set(CREDITS.CLOSED_AT, now)
			.where(CREDITS.ID.eq(id))
			.execute();
	}

	/** Newest first. */
	public List<CreditsRecord> ofUser(UUID userId, int limit) {
		return db.selectFrom(CREDITS)
			.where(CREDITS.USER_ID.eq(userId))
			.orderBy(CREDITS.CREATED_AT.desc(), CREDITS.ID.desc())
			.limit(limit)
			.fetch();
	}

	public List<CreditsRecord> ofProgramme(UUID programmeId, Position after, int limit) {
		return db.selectFrom(CREDITS)
			.where(CREDITS.PROGRAMME_ID.eq(programmeId))
			.and(after == null ? DSL.noCondition()
					: DSL.row(CREDITS.CREATED_AT, CREDITS.ID).lt(after.at(), after.id()))
			.orderBy(CREDITS.CREATED_AT.desc(), CREDITS.ID.desc())
			.limit(limit)
			.fetch();
	}

	/** Santim that this person received from the programme and that were not taken back. */
	public long received(UUID programmeId, UUID userId) {
		return db.select(DSL.coalesce(DSL.sum(CREDITS.AMOUNT_MINOR).cast(SQLDataType.BIGINT), 0L))
			.from(CREDITS)
			.where(CREDITS.PROGRAMME_ID.eq(programmeId))
			.and(CREDITS.USER_ID.eq(userId))
			.and(CREDITS.STATUS.ne("TAKEN_BACK"))
			.fetchSingle()
			.value1();
	}

	public List<UUID> expired(Instant now, int limit) {
		return db.select(CREDITS.ID)
			.from(CREDITS)
			.where(ACTIVE)
			.and(CREDITS.EXPIRES_AT.le(now))
			.orderBy(CREDITS.EXPIRES_AT)
			.limit(limit)
			.fetch(CREDITS.ID);
	}

	// ------------------------------------------------------------------------------------------------ invitations

	public Optional<String> code(UUID userId) {
		return db.select(REFERRAL_CODES.CODE)
			.from(REFERRAL_CODES)
			.where(REFERRAL_CODES.USER_ID.eq(userId))
			.fetchOptional(REFERRAL_CODES.CODE);
	}

	/** Does nothing when this person has a code already, or somebody else this one. */
	public void insertCode(UUID userId, String code, Instant now) {
		db.insertInto(REFERRAL_CODES)
			.set(REFERRAL_CODES.USER_ID, userId)
			.set(REFERRAL_CODES.CODE, code)
			.set(REFERRAL_CODES.CREATED_AT, now)
			.onConflictDoNothing()
			.execute();
	}

	/** Nobody can use it any more, and nobody gets credit for having given it away ({@code Referrals}). */
	public void deleteCode(UUID userId) {
		db.deleteFrom(REFERRAL_CODES).where(REFERRAL_CODES.USER_ID.eq(userId)).execute();
	}

	public Optional<UUID> ownerOf(String code) {
		return db.select(REFERRAL_CODES.USER_ID)
			.from(REFERRAL_CODES)
			.where(REFERRAL_CODES.CODE.eq(code))
			.fetchOptional(REFERRAL_CODES.USER_ID);
	}

	/** @return {@code false} when this person has used a code before */
	public boolean insert(ReferralsRecord referral) {
		return db.insertInto(REFERRALS).set(referral).onConflict(REFERRALS.FRIEND_ID).doNothing().execute() == 1;
	}

	public Optional<ReferralsRecord> referralOf(UUID friendId) {
		return db.selectFrom(REFERRALS).where(REFERRALS.FRIEND_ID.eq(friendId)).fetchOptional();
	}

	/** Friends who have not ridden often enough, or were not rewarded because the budget was used up; oldest first. */
	public List<ReferralsRecord> pending(UUID programmeId) {
		return db.selectFrom(REFERRALS)
			.where(REFERRALS.PROGRAMME_ID.eq(programmeId))
			.and(PENDING)
			.orderBy(REFERRALS.CREATED_AT, REFERRALS.ID)
			.fetch();
	}

	public void rewarded(UUID referralId, Instant now) {
		db.update(REFERRALS)
			.set(REFERRALS.STATUS, "REWARDED")
			.set(REFERRALS.REWARDED_AT, now)
			.where(REFERRALS.ID.eq(referralId))
			.execute();
	}

	public Invited invited(UUID inviterId) {
		return db.select(DSL.count(), DSL.count().filterWhere(REFERRALS.STATUS.eq("REWARDED")))
			.from(REFERRALS)
			.where(REFERRALS.INVITER_ID.eq(inviterId))
			.fetchSingle(row -> new Invited(row.value1(), row.value2()));
	}

	/** @param rewarded of {@code all}, those who have ridden often enough */
	public record Invited(int all, int rewarded) {
	}

}
