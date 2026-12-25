package com.condoride.api.settlement.infrastructure.finance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.jooq.settlement.tables.records.CashLimitsRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashEligibilityHistoryRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.Select;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.CASH_LIMITS;
import static com.condoride.jooq.settlement.Tables.COMMISSION_LIABILITIES;
import static com.condoride.jooq.settlement.Tables.DRIVER_CASH_ELIGIBILITY_HISTORY;
import static com.condoride.jooq.settlement.Tables.DRIVER_CASH_POSITIONS;
import static com.condoride.jooq.settlement.Tables.RIDE_EARNINGS;
import static com.condoride.jooq.settlement.Tables.SETTLEMENT_ALLOCATIONS;

/**
 * Cash positions and limits for finance staff. Only reads, and without locks: every change goes through
 * {@link com.condoride.api.settlement.application.DriverAccounts}. {@code cash_eligible} is not used, because an
 * override ends by itself: what counts is the time of asking.
 */
@Repository
public class PositionReads {

	private final DSLContext db;

	PositionReads(DSLContext db) {
		this.db = db;
	}

	/** What a position has to be to be listed; {@code null} for every one. */
	public enum Selection {

		OWING, NEAR_LIMIT, RESTRICTED, OWN_LIMITS

	}

	/**
	 * Most owed first.
	 *
	 * @param drivers only these, or {@code null} for all
	 * @param after the last position of the previous page, or {@code null}
	 */
	public List<DriverCashPositionsRecord> list(Selection selection, Collection<UUID> drivers, int nearLimitPercent,
			Instant now, Position after, int limit) {
		Condition condition = selection == null ? DSL.noCondition() : condition(selection, nearLimitPercent, now);
		if (drivers != null) {
			condition = condition.and(DRIVER_CASH_POSITIONS.DRIVER_ID.eq(DSL.any(drivers.toArray(UUID[]::new))));
		}
		if (after != null) {
			condition = condition.and(DRIVER_CASH_POSITIONS.OUTSTANDING_MINOR.lt(after.outstandingMinor())
				.or(DRIVER_CASH_POSITIONS.OUTSTANDING_MINOR.eq(after.outstandingMinor())
					.and(DRIVER_CASH_POSITIONS.DRIVER_ID.gt(after.driverId()))));
		}
		return db.selectFrom(DRIVER_CASH_POSITIONS)
			.where(condition)
			.orderBy(DRIVER_CASH_POSITIONS.OUTSTANDING_MINOR.desc(), DRIVER_CASH_POSITIONS.DRIVER_ID)
			.limit(limit)
			.fetch();
	}

	public Optional<DriverCashPositionsRecord> find(UUID driverId) {
		return db.selectFrom(DRIVER_CASH_POSITIONS).where(DRIVER_CASH_POSITIONS.DRIVER_ID.eq(driverId)).fetchOptional();
	}

	/** Since when the oldest open commission is owed; drivers who owe nothing are left out. */
	public Map<UUID, Instant> oldestOwed(Collection<UUID> driverIds) {
		return db.select(COMMISSION_LIABILITIES.DRIVER_ID, DSL.min(COMMISSION_LIABILITIES.CREATED_AT))
			.from(COMMISSION_LIABILITIES)
			.where(COMMISSION_LIABILITIES.DRIVER_ID.in(driverIds))
			.and(LiabilityReads.open())
			.groupBy(COMMISSION_LIABILITIES.DRIVER_ID)
			.fetchMap(COMMISSION_LIABILITIES.DRIVER_ID, row -> row.value2());
	}

	public Totals totals(int nearLimitPercent, Instant now) {
		return db
			.select(DSL.coalesce(DSL.sum(DRIVER_CASH_POSITIONS.OUTSTANDING_MINOR), DSL.zero()),
					DSL.count().filterWhere(condition(Selection.OWING, nearLimitPercent, now)),
					DSL.count().filterWhere(condition(Selection.RESTRICTED, nearLimitPercent, now)),
					DSL.count().filterWhere(condition(Selection.NEAR_LIMIT, nearLimitPercent, now)))
			.from(DRIVER_CASH_POSITIONS)
			.fetchSingle(row -> new Totals(row.value1().longValue(), row.value2(), row.value3(), row.value4()));
	}

	/** Of the rides completed since then, without what was reversed. */
	public long commissionSince(Instant from) {
		return sum(db
			.select(DSL.sum(RIDE_EARNINGS.COMMISSION_CASH_MINOR.plus(RIDE_EARNINGS.COMMISSION_DIGITAL_MINOR)
				.minus(DSL.coalesce(COMMISSION_LIABILITIES.AMOUNT_MINOR, 0L))))
			.from(RIDE_EARNINGS)
			.leftJoin(COMMISSION_LIABILITIES)
			.on(COMMISSION_LIABILITIES.RIDE_ID.eq(RIDE_EARNINGS.RIDE_ID)
				.and(COMMISSION_LIABILITIES.STATUS.eq("REVERSED")))
			.where(RIDE_EARNINGS.COMPLETED_AT.ge(from))
			.fetchSingle()
			.value1());
	}

	public long settledSince(Instant from) {
		return sum(db.select(DSL.sum(SETTLEMENT_ALLOCATIONS.AMOUNT_MINOR))
			.from(SETTLEMENT_ALLOCATIONS)
			.where(SETTLEMENT_ALLOCATIONS.CREATED_AT.ge(from))
			.fetchSingle()
			.value1());
	}

	/** Newest first. */
	public List<DriverCashEligibilityHistoryRecord> history(UUID driverId, int limit) {
		return db.selectFrom(DRIVER_CASH_ELIGIBILITY_HISTORY)
			.where(DRIVER_CASH_ELIGIBILITY_HISTORY.DRIVER_ID.eq(driverId))
			.orderBy(DRIVER_CASH_ELIGIBILITY_HISTORY.AT.desc(), DRIVER_CASH_ELIGIBILITY_HISTORY.ID.desc())
			.limit(limit)
			.fetch();
	}

	/** The general limits; empty while the configured ones apply. */
	public Optional<CashLimitsRecord> generalLimits() {
		return latestLimits(CASH_LIMITS.DRIVER_ID.isNull());
	}

	/** Empty for a driver who has the general limits. */
	public Optional<CashLimitsRecord> ownLimits(UUID driverId) {
		return latestLimits(CASH_LIMITS.DRIVER_ID.eq(driverId)).filter(row -> row.getMaxRides() != null);
	}

	public int countDriversWithOwnLimits() {
		return db.fetchCount(ownLimits(DSL.noCondition()));
	}

	/** Those of these drivers who have limits of their own. */
	public Set<UUID> withOwnLimits(Collection<UUID> driverIds) {
		return db.fetch(ownLimits(CASH_LIMITS.DRIVER_ID.in(driverIds))).intoSet(Record1::value1);
	}

	/** Drivers whose latest limits are not a return to the general ones. */
	private static Select<Record1<UUID>> ownLimits(Condition whose) {
		var latest = DSL.selectDistinct(CASH_LIMITS.DRIVER_ID, CASH_LIMITS.MAX_RIDES)
			.on(CASH_LIMITS.DRIVER_ID)
			.from(CASH_LIMITS)
			.where(CASH_LIMITS.DRIVER_ID.isNotNull())
			.and(whose)
			.orderBy(CASH_LIMITS.DRIVER_ID, CASH_LIMITS.CREATED_AT.desc(), CASH_LIMITS.ID.desc())
			.asTable("latest");
		return DSL.select(latest.field(CASH_LIMITS.DRIVER_ID))
			.from(latest)
			.where(latest.field(CASH_LIMITS.MAX_RIDES).isNotNull());
	}

	private Optional<CashLimitsRecord> latestLimits(Condition whose) {
		return db.selectFrom(CASH_LIMITS)
			.where(whose)
			.orderBy(CASH_LIMITS.CREATED_AT.desc(), CASH_LIMITS.ID.desc())
			.limit(1)
			.fetchOptional();
	}

	private static Condition condition(Selection selection, int nearLimitPercent, Instant now) {
		Condition noOverride = DRIVER_CASH_POSITIONS.OVERRIDE_UNTIL.isNull()
			.or(DRIVER_CASH_POSITIONS.OVERRIDE_UNTIL.le(now));
		return switch (selection) {
			case OWING -> DRIVER_CASH_POSITIONS.OUTSTANDING_MINOR.gt(0L);
			case RESTRICTED -> noOverride.and(reached(100));
			case NEAR_LIMIT -> noOverride.and(reached(nearLimitPercent)).andNot(reached(100));
			case OWN_LIMITS -> DRIVER_CASH_POSITIONS.DRIVER_ID.in(ownLimits(DSL.noCondition()));
		};
	}

	/** Either limit, by this share. */
	private static Condition reached(int percent) {
		Field<Long> rides = DRIVER_CASH_POSITIONS.UNSETTLED_RIDES_COUNT.cast(Long.class).times(100L);
		Field<Long> maxRides = DRIVER_CASH_POSITIONS.MAX_RIDES_THRESHOLD.cast(Long.class).times((long) percent);
		return rides.ge(maxRides)
			.or(DRIVER_CASH_POSITIONS.OUTSTANDING_MINOR.times(100L)
				.ge(DRIVER_CASH_POSITIONS.MAX_AMOUNT_THRESHOLD_MINOR.times((long) percent)));
	}

	private static long sum(BigDecimal value) {
		return value == null ? 0 : value.longValueExact();
	}

	/** A place in the list. */
	public record Position(long outstandingMinor, UUID driverId) {
	}

	public record Totals(long outstandingMinor, int owing, int restricted, int nearLimit) {
	}

}
