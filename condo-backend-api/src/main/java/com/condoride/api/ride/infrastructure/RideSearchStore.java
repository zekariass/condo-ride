package com.condoride.api.ride.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideSearch.Offer;
import com.condoride.api.ride.application.RideSearch.Point;
import com.condoride.api.ride.application.RideSearch.Query;
import com.condoride.api.ride.application.RideSearch.Section;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.jooq.ride.tables.RideSegments;
import com.condoride.jooq.ride.tables.RideServiceLocations;
import com.condoride.jooq.ride.tables.RideStops;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.QuantifiedSelect;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.Table;
import org.jooq.TableField;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.RIDES;
import static com.condoride.jooq.ride.Tables.RIDE_SEGMENTS;
import static com.condoride.jooq.ride.Tables.RIDE_SERVICE_LOCATIONS;
import static com.condoride.jooq.ride.Tables.RIDE_STOPS;

/** The candidate queries of search and the route timeline (technical design §9.4). */
@Repository
public class RideSearchStore {

	private static final RideStops PICKUP = RIDE_STOPS.as("ps");

	private static final RideStops DROPOFF = RIDE_STOPS.as("ds");

	private static final RideServiceLocations PICKUP_SERVICE = RIDE_SERVICE_LOCATIONS.as("pl");

	private static final RideServiceLocations DROPOFF_SERVICE = RIDE_SERVICE_LOCATIONS.as("dl");

	private static final RideSegments SEGMENT = RIDE_SEGMENTS.as("seg");

	private static final Field<Integer> FREE = DSL.field(DSL.name("free", "seats"), Integer.class);

	private final DSLContext db;

	RideSearchStore(DSLContext db) {
		this.db = db;
	}

	public List<Section> sections(Query query, Instant now) {
		TableField<?, Instant> time = query.byArrival() ? DROPOFF.PLANNED_ARRIVAL_AT : PICKUP.PLANNED_DEPARTURE_AT;
		Condition condition = open(query.passengerId(), now)
			.and(PICKUP.PLACE_ID.eq(any(query.originPlaceIds())))
			.and(DROPOFF.PLACE_ID.eq(any(query.destinationPlaceIds())))
			.and(time.between(query.from(), query.to()))
			// Implied by the cutoff and the window, and what lets ride_stops_search_idx skip past and later rides.
			.and(PICKUP.PLANNED_DEPARTURE_AT.gt(now))
			.and(PICKUP.PLANNED_DEPARTURE_AT.le(query.to()))
			.and(FREE.ge(query.seats()));
		if (query.vehicleCategoryCode() != null) {
			condition = condition.and(RIDES.VEHICLE_CATEGORY_CODE.eq(query.vehicleCategoryCode()));
		}
		if (query.cashOnly()) {
			condition = condition.and(RIDES.CASH_ALLOWED.isTrue());
		}
		if (query.publishedAfter() != null) {
			condition = condition.and(RIDES.PUBLISHED_AT.gt(query.publishedAfter()));
		}
		if (query.departingAfter() != null) {
			condition = condition.and(RIDES.DEPARTURE_AT.gt(query.departingAfter()));
		}
		if (query.departingUntil() != null) {
			condition = condition.and(RIDES.DEPARTURE_AT.le(query.departingUntil()));
		}
		if (query.rideIds() != null) {
			condition = condition.and(RIDES.ID.eq(any(query.rideIds())));
		}
		Field<Double> distance = DSL.field("abs(extract(epoch from ({0} - {1})))", Double.class, time,
				DSL.val(query.target(), time.getDataType()));
		return db.select(RIDES.fields())
			.select(PICKUP.SEQ, PICKUP.PLACE_ID, PICKUP.OFFSET_M, PICKUP.PLANNED_DEPARTURE_AT, DROPOFF.SEQ,
					DROPOFF.PLACE_ID, DROPOFF.OFFSET_M, DROPOFF.PLANNED_ARRIVAL_AT, FREE)
			.from(PICKUP)
			.join(PICKUP_SERVICE)
			.on(PICKUP_SERVICE.RIDE_ID.eq(PICKUP.RIDE_ID))
			.and(PICKUP_SERVICE.PLACE_ID.eq(PICKUP.PLACE_ID))
			.and(PICKUP_SERVICE.PICKUP_ENABLED.isTrue())
			.join(DROPOFF)
			.on(DROPOFF.RIDE_ID.eq(PICKUP.RIDE_ID))
			// Only forwards along the ride: the opposite direction can never match.
			.and(DROPOFF.SEQ.gt(PICKUP.SEQ))
			.join(DROPOFF_SERVICE)
			.on(DROPOFF_SERVICE.RIDE_ID.eq(DROPOFF.RIDE_ID))
			.and(DROPOFF_SERVICE.PLACE_ID.eq(DROPOFF.PLACE_ID))
			.and(DROPOFF_SERVICE.DROPOFF_ENABLED.isTrue())
			.join(RIDES)
			.on(RIDES.ID.eq(PICKUP.RIDE_ID))
			.crossJoin(freeSeats(PICKUP.SEQ, DROPOFF.SEQ))
			.where(condition)
			.orderBy(distance, RIDES.ID, PICKUP.SEQ, DROPOFF.SEQ)
			.limit(query.limit())
			.fetch(RideSearchStore::section);
	}

	public List<Section> departures(UUID passengerId, Collection<UUID> routeVersionIds, Instant from, Instant to,
			Instant now, int limit) {
		RideStops start = RIDE_STOPS.as("start");
		RideStops end = RIDE_STOPS.as("end");
		// Between some pickup and drop-off of the ride, no segment is full.
		Condition somewhereFree = DSL.exists(DSL.selectOne()
			.from(start)
			.join(PICKUP_SERVICE)
			.on(PICKUP_SERVICE.RIDE_ID.eq(start.RIDE_ID))
			.and(PICKUP_SERVICE.PLACE_ID.eq(start.PLACE_ID))
			.and(PICKUP_SERVICE.PICKUP_ENABLED.isTrue())
			.join(end)
			.on(end.RIDE_ID.eq(start.RIDE_ID))
			.and(end.SEQ.gt(start.SEQ))
			.join(DROPOFF_SERVICE)
			.on(DROPOFF_SERVICE.RIDE_ID.eq(end.RIDE_ID))
			.and(DROPOFF_SERVICE.PLACE_ID.eq(end.PLACE_ID))
			.and(DROPOFF_SERVICE.DROPOFF_ENABLED.isTrue())
			.where(start.RIDE_ID.eq(RIDES.ID))
			.andNotExists(DSL.selectOne()
				.from(SEGMENT)
				.where(SEGMENT.RIDE_ID.eq(RIDES.ID))
				.and(SEGMENT.SEQ.ge(start.SEQ))
				.and(SEGMENT.SEQ.lt(end.SEQ))
				.and(SEGMENT.SEATS_RESERVED.ge(SEGMENT.CAPACITY_SEATS))));
		return db.select(RIDES.fields())
			.select(PICKUP.SEQ, PICKUP.PLACE_ID, PICKUP.OFFSET_M, PICKUP.PLANNED_DEPARTURE_AT, DROPOFF.SEQ,
					DROPOFF.PLACE_ID, DROPOFF.OFFSET_M, DROPOFF.PLANNED_ARRIVAL_AT, FREE)
			.from(RIDES)
			.join(PICKUP)
			.on(PICKUP.RIDE_ID.eq(RIDES.ID))
			.and(PICKUP.SEQ.eq((short) 0))
			.join(DROPOFF)
			.on(DROPOFF.RIDE_ID.eq(RIDES.ID))
			.and(DROPOFF.SEQ.eq(DSL.select(DSL.max(RIDE_STOPS.SEQ)).from(RIDE_STOPS).where(RIDE_STOPS.RIDE_ID.eq(RIDES.ID))))
			.crossJoin(freeSeats(PICKUP.SEQ, DROPOFF.SEQ))
			.where(open(passengerId, now))
			.and(RIDES.ROUTE_VERSION_ID.eq(any(routeVersionIds)))
			.and(RIDES.DEPARTURE_AT.ge(from))
			.and(RIDES.DEPARTURE_AT.lt(to))
			.and(somewhereFree)
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.limit(limit)
			.fetch(RideSearchStore::section);
	}

	/** Not started, before the cutoff, and driven by somebody else. */
	private static Condition open(UUID passengerId, Instant now) {
		// Inlined, so that the planner can match the partial index rides_bookable_idx.
		return RIDES.STATUS.in(DSL.inline(RideStatus.PUBLISHED.name()), DSL.inline(RideStatus.READY_TO_DEPART.name()))
			.and(RIDES.BOOKING_CUTOFF_AT.gt(now))
			.and(RIDES.DEPARTURE_AT.gt(now))
			.and(RIDES.DRIVER_ID.ne(passengerId));
	}

	/** The fewest free seats on the segments from one stop to another, as {@code free.seats}. */
	private static Table<Record1<Integer>> freeSeats(Field<Short> fromSeq, Field<Short> toSeq) {
		return DSL.lateral(DSL.select(
				DSL.min(SEGMENT.CAPACITY_SEATS.minus(SEGMENT.SEATS_RESERVED)).cast(Integer.class).as("seats"))
			.from(SEGMENT)
			.where(SEGMENT.RIDE_ID.eq(RIDES.ID))
			.and(SEGMENT.SEQ.ge(fromSeq))
			.and(SEGMENT.SEQ.lt(toSeq))
			.asTable("free"));
	}

	private static QuantifiedSelect<Record1<UUID>> any(Collection<UUID> ids) {
		return DSL.any(ids.toArray(UUID[]::new));
	}

	private static Section section(Record row) {
		String currency = row.get(RIDES.CURRENCY);
		Long minimumRevenue = row.get(RIDES.MIN_JOURNEY_REVENUE_MINOR);
		Short minimumPassengers = row.get(RIDES.MIN_PASSENGERS);
		Offer ride = new Offer(row.get(RIDES.ID), row.get(RIDES.DRIVER_ID), row.get(RIDES.VEHICLE_ID),
				row.get(RIDES.VEHICLE_CATEGORY_CODE), row.get(RIDES.ROUTE_VERSION_ID), row.get(RIDES.DEPARTURE_AT),
				row.get(RIDES.PUBLISHED_AT), row.get(RIDES.SEATS_TOTAL), row.get(RIDES.CASH_ALLOWED),
				row.get(RIDES.DIGITAL_ALLOWED), DepartureCommitment.valueOf(row.get(RIDES.DEPARTURE_COMMITMENT)),
				minimumPassengers == null ? null : minimumPassengers.intValue(),
				minimumRevenue == null ? null : new Money(minimumRevenue, currency),
				row.get(RIDES.CONDITIONAL_DEADLINE_AT));
		return new Section(ride,
				new Point(row.get(PICKUP.SEQ), row.get(PICKUP.PLACE_ID), row.get(PICKUP.OFFSET_M),
						row.get(PICKUP.PLANNED_DEPARTURE_AT)),
				new Point(row.get(DROPOFF.SEQ), row.get(DROPOFF.PLACE_ID), row.get(DROPOFF.OFFSET_M),
						row.get(DROPOFF.PLANNED_ARRIVAL_AT)),
				row.get(FREE));
	}

}
