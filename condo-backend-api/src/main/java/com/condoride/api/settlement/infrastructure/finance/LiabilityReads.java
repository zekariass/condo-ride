package com.condoride.api.settlement.infrastructure.finance;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.SelectConditionStep;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.COMMISSION_LIABILITIES;
import static com.condoride.jooq.settlement.Tables.RIDE_EARNINGS;

/** Commission that drivers owe or owed, for finance staff. Only reads. */
@Repository
public class LiabilityReads {

	private final DSLContext db;

	LiabilityReads(DSLContext db) {
		this.db = db;
	}

	static Condition open() {
		return COMMISSION_LIABILITIES.STATUS.in(DSL.inline("OPEN"), DSL.inline("PARTIALLY_SETTLED"));
	}

	public Optional<Liability> find(UUID id) {
		return findAll(List.of(id)).stream().findFirst();
	}

	/** Unknown ids are left out. */
	public List<Liability> findAll(Collection<UUID> ids) {
		return select().where(COMMISSION_LIABILITIES.ID.in(ids)).fetch(LiabilityReads::toLiability);
	}

	/**
	 * @param open the open ones (oldest first), the closed ones, or {@code null} for all (newest first)
	 * @param after the last liability of the previous page, or {@code null}
	 */
	public List<Liability> list(UUID driverId, Boolean open, Position after, int limit) {
		boolean oldestFirst = Boolean.TRUE.equals(open);
		SelectConditionStep<? extends Record> query = select().where(COMMISSION_LIABILITIES.DRIVER_ID.eq(driverId));
		if (open != null) {
			query = query.and(open ? open() : DSL.not(open()));
		}
		if (after != null) {
			var position = DSL.row(COMMISSION_LIABILITIES.CREATED_AT, COMMISSION_LIABILITIES.ID);
			var last = DSL.row(DSL.val(after.createdAt()), DSL.val(after.id()));
			query = query.and(oldestFirst ? position.gt(last) : position.lt(last));
		}
		return query
			.orderBy(oldestFirst ? COMMISSION_LIABILITIES.CREATED_AT.asc() : COMMISSION_LIABILITIES.CREATED_AT.desc(),
					oldestFirst ? COMMISSION_LIABILITIES.ID.asc() : COMMISSION_LIABILITIES.ID.desc())
			.limit(limit)
			.fetch(LiabilityReads::toLiability);
	}

	private org.jooq.SelectOnConditionStep<? extends Record> select() {
		return db
			.select(COMMISSION_LIABILITIES.ID, COMMISSION_LIABILITIES.DRIVER_ID, COMMISSION_LIABILITIES.RIDE_ID,
					COMMISSION_LIABILITIES.AMOUNT_MINOR, COMMISSION_LIABILITIES.OUTSTANDING_MINOR,
					COMMISSION_LIABILITIES.STATUS, COMMISSION_LIABILITIES.CREATED_AT, RIDE_EARNINGS.COMPLETED_AT,
					RIDE_EARNINGS.CASH_FARES_MINOR)
			.from(COMMISSION_LIABILITIES)
			.join(RIDE_EARNINGS)
			.on(RIDE_EARNINGS.RIDE_ID.eq(COMMISSION_LIABILITIES.RIDE_ID));
	}

	private static Liability toLiability(Record row) {
		return new Liability(row.get(COMMISSION_LIABILITIES.ID), row.get(COMMISSION_LIABILITIES.DRIVER_ID),
				row.get(COMMISSION_LIABILITIES.RIDE_ID), row.get(COMMISSION_LIABILITIES.AMOUNT_MINOR),
				row.get(COMMISSION_LIABILITIES.OUTSTANDING_MINOR), row.get(COMMISSION_LIABILITIES.STATUS),
				row.get(COMMISSION_LIABILITIES.CREATED_AT), row.get(RIDE_EARNINGS.COMPLETED_AT),
				row.get(RIDE_EARNINGS.CASH_FARES_MINOR));
	}

	public record Liability(UUID id, UUID driverId, UUID rideId, long amountMinor, long outstandingMinor,
			String status, Instant createdAt, Instant completedAt, long cashFaresMinor) {
	}

	/** A place in the list. */
	public record Position(Instant createdAt, UUID id) {
	}

}
