package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideSupply.Span;
import com.condoride.api.ride.application.RideSupply.Trip;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.RIDES;
import static com.condoride.jooq.ride.Tables.RIDE_SEGMENTS;

@Repository
public class RideSupplyStore {

	private final DSLContext db;

	RideSupplyStore(DSLContext db) {
		this.db = db;
	}

	public List<Trip> departing(Collection<UUID> routeVersionIds, Instant from, Instant to) {
		Field<Integer> free = DSL.field(DSL
			.select(DSL.min(RIDE_SEGMENTS.CAPACITY_SEATS.minus(RIDE_SEGMENTS.SEATS_RESERVED)).cast(Integer.class))
			.from(RIDE_SEGMENTS)
			.where(RIDE_SEGMENTS.RIDE_ID.eq(RIDES.ID)));
		return db.select(RIDES.ID, RIDES.ROUTE_VERSION_ID, RIDES.DEPARTURE_AT, RIDES.SEATS_TOTAL, free)
			.from(RIDES)
			.where(RIDES.ROUTE_VERSION_ID.eq(DSL.any(routeVersionIds.toArray(UUID[]::new))))
			.and(RIDES.STATUS.in(RideStatus.PUBLISHED.name(), RideStatus.READY_TO_DEPART.name(),
					RideStatus.IN_PROGRESS.name(), RideStatus.COMPLETED.name()))
			.and(RIDES.DEPARTURE_AT.between(from, to))
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.fetch(row -> new Trip(row.value1(), row.value2(), row.value3(), row.value4(), row.value5()));
	}

	public List<Span> of(UUID driverId, Instant from, Instant to) {
		return db.select(RIDES.DEPARTURE_AT, RIDES.ARRIVAL_AT)
			.from(RIDES)
			.where(RIDES.DRIVER_ID.eq(driverId))
			.and(RIDES.STATUS.in(RideStatus.ACTIVE.stream().map(Enum::name).toList()))
			.and(RIDES.DEPARTURE_AT.lt(to))
			.and(RIDES.ARRIVAL_AT.gt(from))
			.fetch(row -> new Span(row.value1(), row.value2()));
	}

	public Set<UUID> versionsDriven(UUID driverId, Instant since) {
		return db.selectDistinct(RIDES.ROUTE_VERSION_ID)
			.from(RIDES)
			.where(RIDES.DRIVER_ID.eq(driverId))
			.and(RIDES.DEPARTURE_AT.ge(since))
			.fetchSet(RIDES.ROUTE_VERSION_ID);
	}

}
