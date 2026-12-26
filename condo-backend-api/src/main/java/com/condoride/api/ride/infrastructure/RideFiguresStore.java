package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.ride.application.RideFigures.Position;
import com.condoride.api.ride.application.RideFigures.Trip;
import com.condoride.api.ride.application.RideStatus;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.RIDES;
import static com.condoride.jooq.ride.Tables.RIDE_LOCATION_POINTS;
import static com.condoride.jooq.ride.Tables.RIDE_SEGMENTS;

@Repository
public class RideFiguresStore {

	private final DSLContext db;

	RideFiguresStore(DSLContext db) {
		this.db = db;
	}

	public List<Trip> departing(Instant from, Instant until) {
		Field<Long> meters = RIDE_SEGMENTS.END_OFFSET_M.minus(RIDE_SEGMENTS.START_OFFSET_M).cast(SQLDataType.BIGINT);
		Field<Integer> taken = DSL.coalesce(DSL.max(RIDE_SEGMENTS.SEATS_RESERVED).cast(SQLDataType.INTEGER), 0);
		Field<Long> offeredMeters = DSL
			.coalesce(DSL.sum(meters.times(RIDE_SEGMENTS.CAPACITY_SEATS)).cast(SQLDataType.BIGINT), 0L);
		Field<Long> takenMeters = DSL
			.coalesce(DSL.sum(meters.times(RIDE_SEGMENTS.SEATS_RESERVED)).cast(SQLDataType.BIGINT), 0L);
		return db
			.select(RIDES.ID, RIDES.DRIVER_ID, RIDES.VEHICLE_ID, RIDES.VEHICLE_CATEGORY_CODE, RIDES.ROUTE_VERSION_ID,
					RIDES.ROUTE_DIRECTION_TYPE, RIDES.STATUS, RIDES.DEPARTURE_AT, RIDES.ARRIVAL_AT, RIDES.STARTED_AT,
					RIDES.COMPLETED_AT, RIDES.CANCELLED_AT, RIDES.SEATS_TOTAL, taken, offeredMeters, takenMeters)
			.from(RIDES)
			.leftJoin(RIDE_SEGMENTS)
			.on(RIDE_SEGMENTS.RIDE_ID.eq(RIDES.ID))
			.where(RIDES.DEPARTURE_AT.ge(from))
			.and(RIDES.DEPARTURE_AT.lt(until))
			.and(RIDES.STATUS.ne(RideStatus.DRAFT.name()))
			.groupBy(RIDES.ID)
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.fetch(row -> new Trip(row.get(RIDES.ID), row.get(RIDES.DRIVER_ID), row.get(RIDES.VEHICLE_ID),
					row.get(RIDES.VEHICLE_CATEGORY_CODE), row.get(RIDES.ROUTE_VERSION_ID),
					row.get(RIDES.ROUTE_DIRECTION_TYPE), RideStatus.valueOf(row.get(RIDES.STATUS)),
					row.get(RIDES.DEPARTURE_AT), row.get(RIDES.ARRIVAL_AT), row.get(RIDES.STARTED_AT),
					row.get(RIDES.COMPLETED_AT) != null ? row.get(RIDES.COMPLETED_AT) : row.get(RIDES.CANCELLED_AT),
					row.get(RIDES.SEATS_TOTAL), row.get(taken), row.get(offeredMeters), row.get(takenMeters)));
	}

	public List<Position> trail(UUID rideId) {
		return db.selectFrom(RIDE_LOCATION_POINTS)
			.where(RIDE_LOCATION_POINTS.RIDE_ID.eq(rideId))
			.orderBy(RIDE_LOCATION_POINTS.RECORDED_AT)
			.fetch(row -> new Position(row.getRideId(), row.getRecordedAt(), row.getLocation().getCoordinate().getY(),
					row.getLocation().getCoordinate().getX(), row.getSpeedMps(), row.getAccuracyM()));
	}

}
