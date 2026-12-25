package com.condoride.api.settlement.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.settlement.tables.records.CommissionLiabilitiesRecord;
import com.condoride.jooq.settlement.tables.records.SettlementAllocationsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.COMMISSION_LIABILITIES;
import static com.condoride.jooq.settlement.Tables.RIDE_EARNINGS;
import static com.condoride.jooq.settlement.Tables.SETTLEMENT_ALLOCATIONS;

/** Commission of cash rides and what paid for it. */
@Repository
public class LiabilityStore {

	private static final Condition OPEN = COMMISSION_LIABILITIES.STATUS.in(DSL.inline("OPEN"),
			DSL.inline("PARTIALLY_SETTLED"));

	private final DSLContext db;

	LiabilityStore(DSLContext db) {
		this.db = db;
	}

	public void insert(CommissionLiabilitiesRecord liability) {
		db.insertInto(COMMISSION_LIABILITIES).set(liability).execute();
	}

	public void insert(SettlementAllocationsRecord allocation) {
		db.insertInto(SETTLEMENT_ALLOCATIONS).set(allocation).execute();
	}

	public void update(CommissionLiabilitiesRecord liability) {
		db.update(COMMISSION_LIABILITIES)
			.set(COMMISSION_LIABILITIES.OUTSTANDING_MINOR, liability.getOutstandingMinor())
			.set(COMMISSION_LIABILITIES.REDUCED_MINOR, liability.getReducedMinor())
			.set(COMMISSION_LIABILITIES.STATUS, liability.getStatus())
			.set(COMMISSION_LIABILITIES.CLOSING_JOURNAL_ID, liability.getClosingJournalId())
			.set(COMMISSION_LIABILITIES.SETTLED_AT, liability.getSettledAt())
			.where(COMMISSION_LIABILITIES.ID.eq(liability.getId()))
			.execute();
	}

	public Optional<CommissionLiabilitiesRecord> find(UUID id) {
		return db.selectFrom(COMMISSION_LIABILITIES).where(COMMISSION_LIABILITIES.ID.eq(id)).fetchOptional();
	}

	public CommissionLiabilitiesRecord lock(UUID id) {
		return db.selectFrom(COMMISSION_LIABILITIES).where(COMMISSION_LIABILITIES.ID.eq(id)).forUpdate().fetchSingle();
	}

	/** Oldest first, which is the order in which they are paid. */
	public List<CommissionLiabilitiesRecord> lockOpen(UUID driverId) {
		return db.selectFrom(COMMISSION_LIABILITIES)
			.where(COMMISSION_LIABILITIES.DRIVER_ID.eq(driverId))
			.and(OPEN)
			.orderBy(COMMISSION_LIABILITIES.CREATED_AT, COMMISSION_LIABILITIES.ID)
			.forUpdate()
			.fetch();
	}

	public Optional<Instant> oldestOpen(UUID driverId) {
		return db.select(DSL.min(COMMISSION_LIABILITIES.CREATED_AT))
			.from(COMMISSION_LIABILITIES)
			.where(COMMISSION_LIABILITIES.DRIVER_ID.eq(driverId))
			.and(OPEN)
			.fetchOptional()
			.map(row -> row.value1());
	}

	public Owed owed(UUID driverId) {
		return db.select(DSL.count(), DSL.coalesce(sum(COMMISSION_LIABILITIES.OUTSTANDING_MINOR), 0L))
			.from(COMMISSION_LIABILITIES)
			.where(COMMISSION_LIABILITIES.DRIVER_ID.eq(driverId))
			.and(OPEN)
			.fetchSingle(row -> new Owed(row.value1(), row.value2()));
	}

	/** By driver id; drivers who owe nothing are left out. */
	public Map<UUID, Owed> owed() {
		return db
			.select(COMMISSION_LIABILITIES.DRIVER_ID, DSL.count(), sum(COMMISSION_LIABILITIES.OUTSTANDING_MINOR))
			.from(COMMISSION_LIABILITIES)
			.where(OPEN)
			.groupBy(COMMISSION_LIABILITIES.DRIVER_ID)
			.fetchMap(COMMISSION_LIABILITIES.DRIVER_ID, row -> new Owed(row.value2(), row.value3()));
	}

	/**
	 * Open: oldest first. Closed, in whatever way: newest first.
	 *
	 * @param after the last row of the previous page, or {@code null}
	 */
	public List<Owing> page(UUID driverId, boolean open, Position after, int limit) {
		Condition condition = COMMISSION_LIABILITIES.DRIVER_ID.eq(driverId).and(open ? OPEN : DSL.not(OPEN));
		if (after != null) {
			var position = DSL.row(COMMISSION_LIABILITIES.CREATED_AT, COMMISSION_LIABILITIES.ID);
			condition = condition
				.and(open ? position.gt(after.createdAt(), after.id()) : position.lt(after.createdAt(), after.id()));
		}
		return db
			.select(COMMISSION_LIABILITIES.ID, COMMISSION_LIABILITIES.RIDE_ID, COMMISSION_LIABILITIES.CREATED_AT,
					RIDE_EARNINGS.COMPLETED_AT, RIDE_EARNINGS.CASH_FARES_MINOR, COMMISSION_LIABILITIES.AMOUNT_MINOR,
					COMMISSION_LIABILITIES.OUTSTANDING_MINOR, COMMISSION_LIABILITIES.STATUS)
			.from(COMMISSION_LIABILITIES)
			.join(RIDE_EARNINGS)
			.on(RIDE_EARNINGS.RIDE_ID.eq(COMMISSION_LIABILITIES.RIDE_ID))
			.where(condition)
			.orderBy(open ? List.of(COMMISSION_LIABILITIES.CREATED_AT.asc(), COMMISSION_LIABILITIES.ID.asc())
					: List.of(COMMISSION_LIABILITIES.CREATED_AT.desc(), COMMISSION_LIABILITIES.ID.desc()))
			.limit(limit)
			.fetch(row -> new Owing(row.value1(), row.value2(), row.value3(), row.value4(), row.value5(), row.value6(),
					row.value7(), row.value8()));
	}

	/** Liabilities whose outstanding amount is not what the allocations and the reversal or write-off leave. */
	public List<UUID> inconsistent() {
		Field<Long> allocated = DSL.field(db.select(DSL.coalesce(sum(SETTLEMENT_ALLOCATIONS.AMOUNT_MINOR), 0L))
			.from(SETTLEMENT_ALLOCATIONS)
			.where(SETTLEMENT_ALLOCATIONS.LIABILITY_ID.eq(COMMISSION_LIABILITIES.ID)));
		return db.select(COMMISSION_LIABILITIES.ID)
			.from(COMMISSION_LIABILITIES)
			.where(COMMISSION_LIABILITIES.OUTSTANDING_MINOR.ne(
					COMMISSION_LIABILITIES.AMOUNT_MINOR.minus(allocated).minus(COMMISSION_LIABILITIES.REDUCED_MINOR)))
			.fetch(COMMISSION_LIABILITIES.ID);
	}

	private static Field<Long> sum(Field<Long> amount) {
		return DSL.sum(amount).cast(SQLDataType.BIGINT);
	}

	public record Owed(int rides, long amountMinor) {

		public static final Owed NOTHING = new Owed(0, 0);

	}

	/** A liability with the ride's earnings. */
	public record Owing(UUID id, UUID rideId, Instant createdAt, Instant completedAt, long cashFaresMinor,
			long amountMinor, long outstandingMinor, String status) {
	}

	/** A place in a driver's list. */
	public record Position(Instant createdAt, UUID id) {
	}

}
