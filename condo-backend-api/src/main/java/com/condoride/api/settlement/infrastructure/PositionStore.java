package com.condoride.api.settlement.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.settlement.domain.CashLimits;
import com.condoride.jooq.settlement.tables.records.CashLimitsRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashEligibilityHistoryRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.CASH_LIMITS;
import static com.condoride.jooq.settlement.Tables.DRIVER_CASH_ELIGIBILITY_HISTORY;
import static com.condoride.jooq.settlement.Tables.DRIVER_CASH_POSITIONS;
import static com.condoride.jooq.settlement.Tables.EXECUTED_DECISIONS;

/** Cash positions with their history, limits and the decisions that were carried out. */
@Repository
public class PositionStore {

	/** Held shared while a position is created, and exclusively while the general limits change. */
	private static final String GENERAL_LIMITS_LOCK = "settlement.general-limits";

	private final DSLContext db;

	PositionStore(DSLContext db) {
		this.db = db;
	}

	public Optional<DriverCashPositionsRecord> find(UUID driverId) {
		return db.selectFrom(DRIVER_CASH_POSITIONS)
			.where(DRIVER_CASH_POSITIONS.DRIVER_ID.eq(driverId))
			.fetchOptional();
	}

	public List<DriverCashPositionsRecord> findAll(Collection<UUID> driverIds) {
		return db.selectFrom(DRIVER_CASH_POSITIONS).where(DRIVER_CASH_POSITIONS.DRIVER_ID.in(driverIds)).fetch();
	}

	public Optional<DriverCashPositionsRecord> lock(UUID driverId) {
		return db.selectFrom(DRIVER_CASH_POSITIONS)
			.where(DRIVER_CASH_POSITIONS.DRIVER_ID.eq(driverId))
			.forUpdate()
			.fetchOptional();
	}

	/** Does nothing when somebody else was faster. */
	public void create(DriverCashPositionsRecord position) {
		db.insertInto(DRIVER_CASH_POSITIONS).set(position).onConflictDoNothing().execute();
	}

	public void update(DriverCashPositionsRecord position) {
		db.update(DRIVER_CASH_POSITIONS)
			.set(DRIVER_CASH_POSITIONS.UNSETTLED_RIDES_COUNT, position.getUnsettledRidesCount())
			.set(DRIVER_CASH_POSITIONS.OUTSTANDING_MINOR, position.getOutstandingMinor())
			.set(DRIVER_CASH_POSITIONS.MAX_RIDES_THRESHOLD, position.getMaxRidesThreshold())
			.set(DRIVER_CASH_POSITIONS.MAX_AMOUNT_THRESHOLD_MINOR, position.getMaxAmountThresholdMinor())
			.set(DRIVER_CASH_POSITIONS.CASH_ELIGIBLE, position.getCashEligible())
			.set(DRIVER_CASH_POSITIONS.RESTRICTION_REASON, position.getRestrictionReason())
			.set(DRIVER_CASH_POSITIONS.OVERRIDE_UNTIL, position.getOverrideUntil())
			.set(DRIVER_CASH_POSITIONS.OVERRIDE_BY, position.getOverrideBy())
			.set(DRIVER_CASH_POSITIONS.UPDATED_AT, position.getUpdatedAt())
			.set(DRIVER_CASH_POSITIONS.VERSION, DRIVER_CASH_POSITIONS.VERSION.plus(1))
			.where(DRIVER_CASH_POSITIONS.DRIVER_ID.eq(position.getDriverId()))
			.execute();
	}

	public void insertHistory(DriverCashEligibilityHistoryRecord entry) {
		db.insertInto(DRIVER_CASH_ELIGIBILITY_HISTORY).set(entry).execute();
	}

	/** Everybody, in the order in which positions are locked. */
	public List<UUID> driverIds() {
		return db.select(DRIVER_CASH_POSITIONS.DRIVER_ID)
			.from(DRIVER_CASH_POSITIONS)
			.orderBy(DRIVER_CASH_POSITIONS.DRIVER_ID)
			.fetch(DRIVER_CASH_POSITIONS.DRIVER_ID);
	}

	/** Positions whose override has ended, and those that still have other limits than the general ones they follow. */
	public List<UUID> outdated(CashLimits general, Instant now) {
		var latest = CASH_LIMITS.as("latest");
		Condition ownLimits = DSL.exists(DSL.selectOne()
			.from(DSL.select(latest.MAX_RIDES)
				.from(latest)
				.where(latest.DRIVER_ID.eq(DRIVER_CASH_POSITIONS.DRIVER_ID))
				.orderBy(latest.CREATED_AT.desc(), latest.ID.desc())
				.limit(1)
				.asTable("own", "max_rides"))
			.where(DSL.field(DSL.name("own", "max_rides")).isNotNull()));
		return db.select(DRIVER_CASH_POSITIONS.DRIVER_ID)
			.from(DRIVER_CASH_POSITIONS)
			.where(DRIVER_CASH_POSITIONS.OVERRIDE_UNTIL.le(now))
			.or(DRIVER_CASH_POSITIONS.MAX_RIDES_THRESHOLD.ne(general.maxRides())
				.or(DRIVER_CASH_POSITIONS.MAX_AMOUNT_THRESHOLD_MINOR.ne(general.maxAmountMinor()))
				.andNot(ownLimits))
			.orderBy(DRIVER_CASH_POSITIONS.DRIVER_ID)
			.fetch(DRIVER_CASH_POSITIONS.DRIVER_ID);
	}

	// ------------------------------------------------------------------------------------------------ limits

	public void keepGeneralLimits() {
		db.execute("SELECT pg_advisory_xact_lock_shared(hashtextextended(?, 0))", GENERAL_LIMITS_LOCK);
	}

	public void lockGeneralLimits() {
		db.execute("SELECT pg_advisory_xact_lock(hashtextextended(?, 0))", GENERAL_LIMITS_LOCK);
	}

	public void insert(CashLimitsRecord limits) {
		db.insertInto(CASH_LIMITS).set(limits).execute();
	}

	/**
	 * @param driverId {@code null} for the general limits
	 * @return empty when none were set, or when the driver was put back on the general ones
	 */
	public Optional<CashLimits> limits(UUID driverId) {
		return db.selectFrom(CASH_LIMITS)
			.where(driverId == null ? CASH_LIMITS.DRIVER_ID.isNull() : CASH_LIMITS.DRIVER_ID.eq(driverId))
			.orderBy(CASH_LIMITS.CREATED_AT.desc(), CASH_LIMITS.ID.desc())
			.limit(1)
			.fetchOptional()
			.filter(row -> row.getMaxRides() != null)
			.map(row -> new CashLimits(row.getMaxRides(), row.getMaxAmountMinor()));
	}

	// ------------------------------------------------------------------------------------------------ decisions

	/** @return {@code false} when it was carried out before; waits for another transaction that is doing it */
	public boolean claim(UUID approvalId, String action, UUID targetId, Instant now) {
		return db.insertInto(EXECUTED_DECISIONS)
			.set(EXECUTED_DECISIONS.APPROVAL_ID, approvalId)
			.set(EXECUTED_DECISIONS.ACTION, action)
			.set(EXECUTED_DECISIONS.TARGET_ID, targetId)
			.set(EXECUTED_DECISIONS.EXECUTED_AT, now)
			.onConflictDoNothing()
			.execute() == 1;
	}

	public boolean claimedFor(UUID approvalId, String action, UUID targetId) {
		return db.fetchExists(EXECUTED_DECISIONS, EXECUTED_DECISIONS.APPROVAL_ID.eq(approvalId)
			.and(EXECUTED_DECISIONS.ACTION.eq(action))
			.and(EXECUTED_DECISIONS.TARGET_ID.isNotDistinctFrom(targetId)));
	}

}
