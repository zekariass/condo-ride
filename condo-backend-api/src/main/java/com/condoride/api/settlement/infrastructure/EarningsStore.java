package com.condoride.api.settlement.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.jooq.settlement.tables.records.RideEarningsRecord;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.COMMISSION_LIABILITIES;
import static com.condoride.jooq.settlement.Tables.RIDE_EARNINGS;
import static com.condoride.jooq.settlement.Tables.SETTLED_SINCE;

/** Earnings of completed rides. */
@Repository
public class EarningsStore {

	private final DSLContext db;

	EarningsStore(DSLContext db) {
		this.db = db;
	}

	public void insert(RideEarningsRecord earnings) {
		db.insertInto(RIDE_EARNINGS).set(earnings).execute();
	}

	/**
	 * Per calendar day in Addis Ababa, days without rides left out. Commission that was reversed does not count.
	 *
	 * @param from included, {@code to} excluded
	 */
	public List<Day> days(UUID driverId, Instant from, Instant to) {
		Field<LocalDate> day = DSL.field("({0} AT TIME ZONE 'Africa/Addis_Ababa')::date", SQLDataType.LOCALDATE,
				RIDE_EARNINGS.COMPLETED_AT);
		Field<Long> reversed = DSL.coalesce(COMMISSION_LIABILITIES.AMOUNT_MINOR, 0L);
		return db
			.select(day, sum(RIDE_EARNINGS.CASH_FARES_MINOR), sum(RIDE_EARNINGS.DIGITAL_FARES_MINOR),
					sum(RIDE_EARNINGS.COMMISSION_CASH_MINOR.plus(RIDE_EARNINGS.COMMISSION_DIGITAL_MINOR)
						.minus(RIDE_EARNINGS.WAIVED_MINOR)
						.minus(reversed)),
					DSL.count(), sum(RIDE_EARNINGS.RIDERS), sum(RIDE_EARNINGS.SEATS_OFFERED))
			.from(RIDE_EARNINGS)
			.leftJoin(COMMISSION_LIABILITIES)
			.on(COMMISSION_LIABILITIES.RIDE_ID.eq(RIDE_EARNINGS.RIDE_ID)
				.and(COMMISSION_LIABILITIES.STATUS.eq("REVERSED")))
			.where(RIDE_EARNINGS.DRIVER_ID.eq(driverId))
			.and(RIDE_EARNINGS.COMPLETED_AT.ge(from))
			.and(RIDE_EARNINGS.COMPLETED_AT.lt(to))
			.groupBy(day)
			.orderBy(day)
			.fetch(row -> new Day(row.value1(), row.value2(), row.value3(), row.value4(), row.value5(), row.value6(),
					row.value7()));
	}

	private static Field<Long> sum(Field<? extends Number> amount) {
		return DSL.sum(amount).cast(SQLDataType.BIGINT);
	}

	/** By ride id: the commission on cash that was settled, and the part that was made a liability or waived. */
	public Map<UUID, Settled> settled(Collection<UUID> rideIds) {
		return db
			.select(RIDE_EARNINGS.RIDE_ID, RIDE_EARNINGS.COMMISSION_CASH_MINOR,
					DSL.coalesce(COMMISSION_LIABILITIES.COMMISSION_MINOR, 0L).plus(RIDE_EARNINGS.WAIVED_MINOR))
			.from(RIDE_EARNINGS)
			.leftJoin(COMMISSION_LIABILITIES)
			.on(COMMISSION_LIABILITIES.RIDE_ID.eq(RIDE_EARNINGS.RIDE_ID))
			.where(RIDE_EARNINGS.RIDE_ID.in(rideIds))
			.fetchMap(RIDE_EARNINGS.RIDE_ID, row -> new Settled(row.value2(), row.value3()));
	}

	/** Rides that were completed earlier were never settled. */
	public Instant settledSince() {
		return db.select(SETTLED_SINCE.AT).from(SETTLED_SINCE).fetchSingle(SETTLED_SINCE.AT);
	}

	public record Day(LocalDate date, long cashFaresMinor, long digitalFaresMinor, long commissionMinor, int trips,
			long riders, long seatsOffered) {
	}

	public record Settled(long commissionMinor, long accountedMinor) {
	}

}
