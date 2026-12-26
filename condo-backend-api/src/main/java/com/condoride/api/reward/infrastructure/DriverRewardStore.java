package com.condoride.api.reward.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.reward.infrastructure.ProgrammeStore.Position;
import com.condoride.jooq.reward.tables.records.CommissionWaiversRecord;
import com.condoride.jooq.reward.tables.records.DriverAwardsRecord;
import com.condoride.jooq.reward.tables.records.ProgressRecord;
import com.condoride.jooq.reward.tables.records.QualifyingRidesRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.reward.Tables.COMMISSION_WAIVERS;
import static com.condoride.jooq.reward.Tables.DRIVER_AWARDS;
import static com.condoride.jooq.reward.Tables.PROGRESS;
import static com.condoride.jooq.reward.Tables.QUALIFYING_RIDES;

/** What counts for drivers, what they received, and which commission that took off. */
@Repository
public class DriverRewardStore {

	/** Written into the statement, so that the partial index is used. */
	private static final Condition ACTIVE = DRIVER_AWARDS.STATUS.eq(DSL.inline("ACTIVE"));

	private final DSLContext db;

	DriverRewardStore(DSLContext db) {
		this.db = db;
	}

	/** @return {@code false} when this ride was counted before */
	public boolean insert(QualifyingRidesRecord ride) {
		return db.insertInto(QUALIFYING_RIDES).set(ride).onConflictDoNothing().execute() == 1;
	}

	/** Adds the value and returns the progress after it. */
	public ProgressRecord add(UUID programmeId, UUID driverId, String periodKey, int value, int threshold, Instant now) {
		return db.insertInto(PROGRESS)
			.set(PROGRESS.PROGRAMME_ID, programmeId)
			.set(PROGRESS.DRIVER_ID, driverId)
			.set(PROGRESS.PERIOD_KEY, periodKey)
			.set(PROGRESS.VALUE, value)
			.set(PROGRESS.REACHED_AT, value >= threshold ? now : null)
			.onConflict(PROGRESS.PROGRAMME_ID, PROGRESS.DRIVER_ID, PROGRESS.PERIOD_KEY)
			.doUpdate()
			.set(PROGRESS.VALUE, PROGRESS.VALUE.plus(value))
			.set(PROGRESS.REACHED_AT, DSL.coalesce(PROGRESS.REACHED_AT,
					DSL.when(PROGRESS.VALUE.plus(value).ge(threshold), DSL.val(now, PROGRESS.REACHED_AT.getDataType()))))
			.returning()
			.fetchSingle();
	}

	/** Reached, but not rewarded because the budget was used up; the first one first. */
	public List<ProgressRecord> waiting(UUID programmeId) {
		return db.selectFrom(PROGRESS)
			.where(PROGRESS.PROGRAMME_ID.eq(programmeId))
			.and(PROGRESS.REACHED_AT.isNotNull())
			.and(PROGRESS.AWARDED_AT.isNull())
			.orderBy(PROGRESS.REACHED_AT, PROGRESS.DRIVER_ID, PROGRESS.PERIOD_KEY)
			.fetch();
	}

	public void awarded(ProgressRecord progress, Instant now) {
		db.update(PROGRESS)
			.set(PROGRESS.AWARDED_AT, now)
			.where(PROGRESS.PROGRAMME_ID.eq(progress.getProgrammeId()))
			.and(PROGRESS.DRIVER_ID.eq(progress.getDriverId()))
			.and(PROGRESS.PERIOD_KEY.eq(progress.getPeriodKey()))
			.execute();
	}

	/** Of one driver in these periods, and whatever still waits for its reward. */
	public List<ProgressRecord> progress(UUID driverId, Collection<String> periodKeys) {
		return db.selectFrom(PROGRESS)
			.where(PROGRESS.DRIVER_ID.eq(driverId))
			.and(PROGRESS.PERIOD_KEY.in(periodKeys)
				.or(PROGRESS.REACHED_AT.isNotNull().and(PROGRESS.AWARDED_AT.isNull())))
			.orderBy(PROGRESS.PERIOD_KEY)
			.fetch();
	}

	public void insert(DriverAwardsRecord award) {
		db.insertInto(DRIVER_AWARDS).set(award).execute();
	}

	public void update(DriverAwardsRecord award) {
		db.update(DRIVER_AWARDS)
			.set(DRIVER_AWARDS.JOURNEYS_LEFT, award.getJourneysLeft())
			.set(DRIVER_AWARDS.STATUS, award.getStatus())
			.set(DRIVER_AWARDS.CLOSED_AT, award.getClosedAt())
			.where(DRIVER_AWARDS.ID.eq(award.getId()))
			.execute();
	}

	public Optional<DriverAwardsRecord> find(UUID id) {
		return db.selectFrom(DRIVER_AWARDS).where(DRIVER_AWARDS.ID.eq(id)).fetchOptional();
	}

	public Optional<DriverAwardsRecord> lock(UUID id) {
		return db.selectFrom(DRIVER_AWARDS).where(DRIVER_AWARDS.ID.eq(id)).forUpdate().fetchOptional();
	}

	/** The free journeys that end first, locked. */
	public Optional<DriverAwardsRecord> lockFree(UUID driverId, Instant at) {
		return db.selectFrom(DRIVER_AWARDS)
			.where(DRIVER_AWARDS.DRIVER_ID.eq(driverId))
			.and(ACTIVE)
			.and(DRIVER_AWARDS.EXPIRES_AT.gt(at))
			.orderBy(DRIVER_AWARDS.EXPIRES_AT, DRIVER_AWARDS.ID)
			.limit(1)
			.forUpdate()
			.fetchOptional();
	}

	/** With journeys left, those that end first before the others. */
	public List<DriverAwardsRecord> free(UUID driverId, Instant now) {
		return db.selectFrom(DRIVER_AWARDS)
			.where(DRIVER_AWARDS.DRIVER_ID.eq(driverId))
			.and(ACTIVE)
			.and(DRIVER_AWARDS.EXPIRES_AT.gt(now))
			.orderBy(DRIVER_AWARDS.EXPIRES_AT, DRIVER_AWARDS.ID)
			.fetch();
	}

	/** Newest first. */
	public List<DriverAwardsRecord> ofDriver(UUID driverId, int limit) {
		return db.selectFrom(DRIVER_AWARDS)
			.where(DRIVER_AWARDS.DRIVER_ID.eq(driverId))
			.orderBy(DRIVER_AWARDS.ISSUED_AT.desc(), DRIVER_AWARDS.ID.desc())
			.limit(limit)
			.fetch();
	}

	public List<DriverAwardsRecord> ofProgramme(UUID programmeId, Position after, int limit) {
		return db.selectFrom(DRIVER_AWARDS)
			.where(DRIVER_AWARDS.PROGRAMME_ID.eq(programmeId))
			.and(after == null ? DSL.noCondition()
					: DSL.row(DRIVER_AWARDS.ISSUED_AT, DRIVER_AWARDS.ID).lt(after.at(), after.id()))
			.orderBy(DRIVER_AWARDS.ISSUED_AT.desc(), DRIVER_AWARDS.ID.desc())
			.limit(limit)
			.fetch();
	}

	public List<UUID> expired(Instant now, int limit) {
		return db.select(DRIVER_AWARDS.ID)
			.from(DRIVER_AWARDS)
			.where(ACTIVE)
			.and(DRIVER_AWARDS.EXPIRES_AT.le(now))
			.orderBy(DRIVER_AWARDS.EXPIRES_AT)
			.limit(limit)
			.fetch(DRIVER_AWARDS.ID);
	}

	public void insert(CommissionWaiversRecord waiver) {
		db.insertInto(COMMISSION_WAIVERS).set(waiver).execute();
	}

	/** Santim. @param to excluded */
	public long waived(Instant from, Instant to) {
		return db
			.select(DSL.coalesce(DSL.sum(COMMISSION_WAIVERS.WAIVED_MINOR).cast(SQLDataType.BIGINT), 0L))
			.from(COMMISSION_WAIVERS)
			.where(COMMISSION_WAIVERS.APPLIED_AT.ge(from))
			.and(COMMISSION_WAIVERS.APPLIED_AT.lt(to))
			.fetchSingle()
			.value1();
	}

}
