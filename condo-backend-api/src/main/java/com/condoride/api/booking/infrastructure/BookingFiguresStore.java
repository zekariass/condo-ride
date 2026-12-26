package com.condoride.api.booking.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.booking.application.BookingFigures.Booked;
import com.condoride.api.booking.application.BookingFigures.Figures;
import com.condoride.api.booking.application.BookingStatus;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.booking.Tables.BOOKINGS;

@Repository
public class BookingFiguresStore {

	private static final Condition CARRIED = BOOKINGS.STATUS.in(BookingStatus.BOARDED.name(),
			BookingStatus.COMPLETED.name());

	private final DSLContext db;

	BookingFiguresStore(DSLContext db) {
		this.db = db;
	}

	public Map<UUID, Figures> of(Collection<UUID> rideIds) {
		Field<Integer> passengers = seats(CARRIED);
		Field<Integer> joined = seats(CARRIED.and(BOOKINGS.PARTICIPATION_TYPE.eq("EN_ROUTE")));
		Field<Integer> noShows = seats(BOOKINGS.STATUS.eq(BookingStatus.NO_SHOW.name()));
		Field<Integer> cancelled = DSL.count().filterWhere(BOOKINGS.STATUS.eq(BookingStatus.CANCELLED.name()));
		Field<Long> fares = DSL.coalesce(DSL.sum(BOOKINGS.FARE_TOTAL_MINOR).filterWhere(CARRIED).cast(SQLDataType.BIGINT),
				0L);
		return db.select(BOOKINGS.RIDE_ID, passengers, joined, noShows, cancelled, fares)
			.from(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(DSL.any(rideIds.toArray(UUID[]::new))))
			.groupBy(BOOKINGS.RIDE_ID)
			.fetchMap(BOOKINGS.RIDE_ID, row -> new Figures(row.value2(), row.value3(), row.value4(), row.value5(),
					row.value6()));
	}

	public Booked bookedAt(Collection<UUID> rideIds, Instant at) {
		return db
			.select(DSL.coalesce(DSL.sum(BOOKINGS.SEATS).cast(SQLDataType.INTEGER), 0),
					DSL.coalesce(DSL.sum(BOOKINGS.FARE_TOTAL_MINOR).cast(SQLDataType.BIGINT), 0L))
			.from(BOOKINGS)
			.where(BOOKINGS.RIDE_ID.eq(DSL.any(rideIds.toArray(UUID[]::new))))
			.and(BOOKINGS.CONFIRMED_AT.le(at))
			.and(BOOKINGS.CANCELLED_AT.isNull().or(BOOKINGS.CANCELLED_AT.gt(at)))
			.fetchSingle(row -> new Booked(row.value1(), row.value2()));
	}

	private static Field<Integer> seats(Condition of) {
		return DSL.coalesce(DSL.sum(BOOKINGS.SEATS).filterWhere(of).cast(SQLDataType.INTEGER), 0);
	}

}
