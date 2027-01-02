package com.condoride.api.settlement.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.settlement.application.EarningsFigures.DriverTotal;
import com.condoride.api.settlement.application.EarningsFigures.Earned;
import com.condoride.jooq.settlement.tables.records.RideEarningsRecord;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.COMMISSION_LIABILITIES;
import static com.condoride.jooq.settlement.Tables.RIDE_EARNINGS;
import static com.condoride.jooq.settlement.Tables.SETTLED_SINCE;

/** Earnings of completed rides. */
@Repository
public class EarningsStore {

	/** What a driver gives of a ride in the end; to be read from {@link #withReversed()}. */
	private static final Field<Long> COMMISSION = RIDE_EARNINGS.COMMISSION_CASH_MINOR
		.plus(RIDE_EARNINGS.COMMISSION_DIGITAL_MINOR)
		.minus(RIDE_EARNINGS.WAIVED_MINOR)
		.minus(DSL.coalesce(COMMISSION_LIABILITIES.AMOUNT_MINOR, 0L));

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
		return db
			.select(day, sum(RIDE_EARNINGS.CASH_FARES_MINOR), sum(RIDE_EARNINGS.DIGITAL_FARES_MINOR),
					sum(RIDE_EARNINGS.PICKUP_SURCHARGES_MINOR), sum(COMMISSION), DSL.count(), sum(RIDE_EARNINGS.RIDERS), sum(RIDE_EARNINGS.SEATS_OFFERED))
			.from(withReversed())
			.where(RIDE_EARNINGS.DRIVER_ID.eq(driverId))
			.and(RIDE_EARNINGS.COMPLETED_AT.ge(from))
			.and(RIDE_EARNINGS.COMPLETED_AT.lt(to))
			.groupBy(day)
			.orderBy(day)
			.fetch(row -> new Day(row.value1(), row.value2(), row.value3(), row.value4(), row.value5(), row.value6(),
					row.value7(), row.value8()));
	}

	/** By ride id; rides that are not settled are left out. */
	public Map<UUID, Earned> ofRides(Collection<UUID> rideIds) {
		return db.select(RIDE_EARNINGS.RIDE_ID, RIDE_EARNINGS.CASH_FARES_MINOR, RIDE_EARNINGS.DIGITAL_FARES_MINOR,
				RIDE_EARNINGS.PICKUP_SURCHARGES_MINOR, COMMISSION)
			.from(withReversed())
			.where(RIDE_EARNINGS.RIDE_ID.eq(DSL.any(rideIds.toArray(UUID[]::new))))
			.fetchMap(RIDE_EARNINGS.RIDE_ID, row -> new Earned(row.value2(), row.value3(), row.value4(), row.value5()));
	}

	/** Rides completed from {@code from} on and before {@code until}, by driver id. */
	public List<DriverTotal> byDriver(Instant from, Instant until) {
		return db
			.select(RIDE_EARNINGS.DRIVER_ID, DSL.count(), sum(RIDE_EARNINGS.RIDERS), sum(RIDE_EARNINGS.CASH_FARES_MINOR),
					sum(RIDE_EARNINGS.DIGITAL_FARES_MINOR), sum(RIDE_EARNINGS.PICKUP_SURCHARGES_MINOR), sum(COMMISSION))
			.from(withReversed())
			.where(RIDE_EARNINGS.COMPLETED_AT.ge(from))
			.and(RIDE_EARNINGS.COMPLETED_AT.lt(until))
			.groupBy(RIDE_EARNINGS.DRIVER_ID)
			.orderBy(RIDE_EARNINGS.DRIVER_ID)
			.fetch(row -> new DriverTotal(row.value1(), row.value2(), row.value3().intValue(),
					new Earned(row.value4(), row.value5(), row.value6(), row.value7())));
	}

	/** Every ride's earnings, with its liability only where that was reversed. */
	private static Table<?> withReversed() {
		return RIDE_EARNINGS.leftJoin(COMMISSION_LIABILITIES)
			.on(COMMISSION_LIABILITIES.RIDE_ID.eq(RIDE_EARNINGS.RIDE_ID)
				.and(COMMISSION_LIABILITIES.STATUS.eq("REVERSED")));
	}

	private static Field<Long> sum(Field<? extends Number> amount) {
		return DSL.sum(amount).cast(SQLDataType.BIGINT);
	}

	/** By ride id: the commission on cash that was settled, and the part that was made a liability or waived (first). */
	public Map<UUID, Settled> settled(Collection<UUID> rideIds) {
		return db
			.select(RIDE_EARNINGS.RIDE_ID, RIDE_EARNINGS.COMMISSION_CASH_MINOR,
					DSL.coalesce(COMMISSION_LIABILITIES.COMMISSION_MINOR, 0L)
						.plus(DSL.least(RIDE_EARNINGS.WAIVED_MINOR, RIDE_EARNINGS.COMMISSION_CASH_MINOR)))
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

	public record Day(LocalDate date, long cashFaresMinor, long digitalFaresMinor, long pickupSurchargesMinor,
			long commissionMinor, int trips,
			long riders, long seatsOffered) {
	}

	public record Settled(long commissionMinor, long accountedMinor) {
	}

}
