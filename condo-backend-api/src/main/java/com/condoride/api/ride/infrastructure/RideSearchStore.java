package com.condoride.api.ride.infrastructure;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.payment.application.CashPayment;
import com.condoride.api.payment.application.OnlinePayment;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.Punctuality;
import com.condoride.api.ride.application.RideSearch.Offer;
import com.condoride.api.ride.application.RideSearch.OnTheWayQuery;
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
import org.jooq.OrderField;
import org.jooq.QuantifiedSelect;
import org.jooq.Record;
import org.jooq.Record1;
import org.jooq.Result;
import org.jooq.Table;
import org.jooq.TableField;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.ride.Tables.DRIVER_JOIN_PAUSES;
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

	private final OnlinePayment onlinePayment;

	private final CashPayment cashPayment;

	RideSearchStore(DSLContext db, OnlinePayment onlinePayment, CashPayment cashPayment) {
		this.cashPayment = cashPayment;
		this.onlinePayment = onlinePayment;
		this.db = db;
	}

	public List<Section> sections(Query query, Instant now) {
		TableField<?, Instant> time = query.byArrival() ? DROPOFF.PLANNED_ARRIVAL_AT : PICKUP.PLANNED_DEPARTURE_AT;
		Condition condition = open(query.passengerId(), now)
			.and(wanted(query.originPlaceIds(), query.destinationPlaceIds(), query.seats(), query.vehicleCategoryCode(),
					query.cashOnly(), query.publishedAfter(), query.rideIds()))
			.and(time.between(query.from(), query.to()))
			// Implied by the cutoff and the window, and what lets ride_stops_search_idx skip past and later rides.
			.and(PICKUP.PLANNED_DEPARTURE_AT.gt(now))
			.and(PICKUP.PLANNED_DEPARTURE_AT.le(query.to()));
		if (query.departingAfter() != null) {
			condition = condition.and(RIDES.DEPARTURE_AT.gt(query.departingAfter()));
		}
		if (query.departingUntil() != null) {
			condition = condition.and(RIDES.DEPARTURE_AT.le(query.departingUntil()));
		}
		Field<Double> distance = DSL.field("abs(extract(epoch from ({0} - {1})))", Double.class, time,
				DSL.val(query.target(), time.getDataType()));
		return pairs(condition, List.of(distance, RIDES.ID, PICKUP.SEQ, DROPOFF.SEQ), query.limit());
	}

	/** Rides under way, wherever the vehicle is; the latest departures first, which are the least likely to be past. */
	public List<Section> sectionsOnTheWay(OnTheWayQuery query) {
		return pairs(
				onTheWay(query.passengerId())
					.and(wanted(query.originPlaceIds(), query.destinationPlaceIds(), query.seats(),
							query.vehicleCategoryCode(), query.cashOnly(), query.publishedAfter(), query.rideIds()))
					.and(PICKUP.DEPARTED_AT.isNull()),
				List.of(RIDES.DEPARTURE_AT.desc(), RIDES.ID, PICKUP.SEQ, DROPOFF.SEQ), query.limit());
	}

	private static Condition wanted(Collection<UUID> origins, Collection<UUID> destinations, int seats,
			String vehicleCategoryCode, boolean cashOnly, Instant publishedAfter, Collection<UUID> rideIds) {
		Condition condition = FREE.ge(seats);
		if (origins != null) {
			// Said of both tables, though they are joined on it: else the planner reads every place of every ride.
			condition = condition.and(PICKUP.PLACE_ID.eq(any(origins))).and(PICKUP_SERVICE.PLACE_ID.eq(any(origins)));
		}
		if (destinations != null) {
			condition = condition.and(DROPOFF.PLACE_ID.eq(any(destinations)))
				.and(DROPOFF_SERVICE.PLACE_ID.eq(any(destinations)));
		}
		if (vehicleCategoryCode != null) {
			condition = condition.and(RIDES.VEHICLE_CATEGORY_CODE.eq(vehicleCategoryCode));
		}
		if (cashOnly) {
			condition = condition.and(RIDES.CASH_ALLOWED.isTrue());
		}
		if (publishedAfter != null) {
			condition = condition.and(RIDES.PUBLISHED_AT.gt(publishedAfter));
		}
		if (rideIds != null) {
			condition = condition.and(RIDES.ID.eq(any(rideIds)));
		}
		return condition;
	}

	/** Every pickup with every later drop-off, as {@link #PICKUP} and {@link #DROPOFF}. */
	private List<Section> pairs(Condition condition, List<? extends OrderField<?>> order, int limit) {
		return sections(db.select(RIDES.fields())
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
			.orderBy(order)
			.limit(limit)
			.fetch());
	}

	public List<Section> departures(UUID passengerId, Collection<UUID> routeVersionIds, Instant from, Instant to,
			Instant now, int limit) {
		return wholeRoutes(open(passengerId, now).and(RIDES.DEPARTURE_AT.gt(now))
			.and(RIDES.DEPARTURE_AT.ge(from))
			.and(RIDES.DEPARTURE_AT.lt(to)), routeVersionIds, limit);
	}

	/** Under way, wherever the vehicle is. */
	public List<Section> departuresOnTheWay(UUID passengerId, Collection<UUID> routeVersionIds, int limit) {
		return wholeRoutes(onTheWay(passengerId), routeVersionIds, limit);
	}

	/** From the first pickup of the ride to its last drop-off. */
	private List<Section> wholeRoutes(Condition condition, Collection<UUID> routeVersionIds, int limit) {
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
		return sections(db.select(RIDES.fields())
			.select(PICKUP.SEQ, PICKUP.PLACE_ID, PICKUP.OFFSET_M, PICKUP.PLANNED_DEPARTURE_AT, DROPOFF.SEQ,
					DROPOFF.PLACE_ID, DROPOFF.OFFSET_M, DROPOFF.PLANNED_ARRIVAL_AT, FREE)
			.from(RIDES)
			.join(PICKUP)
			.on(PICKUP.RIDE_ID.eq(RIDES.ID))
			.and(PICKUP.SEQ.eq(DSL.select(DSL.min(start.SEQ))
				.from(start)
				.join(PICKUP_SERVICE)
				.on(PICKUP_SERVICE.RIDE_ID.eq(start.RIDE_ID))
				.and(PICKUP_SERVICE.PLACE_ID.eq(start.PLACE_ID))
				.and(PICKUP_SERVICE.PICKUP_ENABLED.isTrue())
				.where(start.RIDE_ID.eq(RIDES.ID))))
			.join(DROPOFF)
			.on(DROPOFF.RIDE_ID.eq(RIDES.ID))
			.and(DROPOFF.SEQ.eq(DSL.select(DSL.max(end.SEQ))
				.from(end)
				.join(DROPOFF_SERVICE)
				.on(DROPOFF_SERVICE.RIDE_ID.eq(end.RIDE_ID))
				.and(DROPOFF_SERVICE.PLACE_ID.eq(end.PLACE_ID))
				.and(DROPOFF_SERVICE.DROPOFF_ENABLED.isTrue())
				.where(end.RIDE_ID.eq(RIDES.ID))))
			.crossJoin(freeSeats(PICKUP.SEQ, DROPOFF.SEQ))
			.where(condition)
			.and(RIDES.ROUTE_VERSION_ID.eq(any(routeVersionIds)))
			.and(somewhereFree)
			.orderBy(RIDES.DEPARTURE_AT, RIDES.ID)
			.limit(limit)
			.fetch());
	}

	/** By ride id; rides published by hand are left out. */
	public Map<UUID, UUID> schedules(Collection<UUID> rideIds) {
		return db.select(RIDES.ID, RIDES.SCHEDULE_ID)
			.from(RIDES)
			.where(RIDES.ID.in(rideIds))
			.and(RIDES.SCHEDULE_ID.isNotNull())
			.fetchMap(RIDES.ID, RIDES.SCHEDULE_ID);
	}

	/** Completed rides by driver id; drivers without any are left out. */
	public Map<UUID, Punctuality.Tally> punctuality(Collection<UUID> driverIds, Instant departedSince, Duration tolerance) {
		Field<Integer> onTime = DSL.count()
			.filterWhere(DSL.condition("{0} <= {1} + {2} * interval '1 second'", RIDES.STARTED_AT, RIDES.DEPARTURE_AT,
					DSL.inline(tolerance.toSeconds())));
		return db.select(RIDES.DRIVER_ID, DSL.count(), onTime)
			.from(RIDES)
			.where(RIDES.DRIVER_ID.in(driverIds))
			.and(RIDES.STATUS.eq(RideStatus.COMPLETED.name()))
			.and(RIDES.DEPARTURE_AT.ge(departedSince))
			.groupBy(RIDES.DRIVER_ID)
			.fetchMap(RIDES.DRIVER_ID, row -> new Punctuality.Tally(row.value2(), row.value3()));
	}

	/**
	 * Not started, before the cutoff, and driven by somebody else. The cutoff is never after the departure
	 * (rides_times_check). Search leaves the departure unsaid on purpose: the planner cannot estimate a time that is
	 * bound as a parameter, and would read every open ride of all routes from rides_bookable_idx.
	 */
	private static Condition open(UUID passengerId, Instant now) {
		// Inlined, so that the planner can match the partial index.
		return RIDES.STATUS.in(DSL.inline(RideStatus.PUBLISHED.name()), DSL.inline(RideStatus.READY_TO_DEPART.name()))
			.and(RIDES.BOOKING_CUTOFF_AT.gt(now))
			.and(notDrivenBy(passengerId));
	}

	/** Started, taking requests, and driven by somebody else who is online. */
	private static Condition onTheWay(UUID passengerId) {
		// As in the partial index rides_en_route_idx.
		return RIDES.STATUS.eq(DSL.inline(RideStatus.IN_PROGRESS.name()))
			.and(DSL.condition(RIDES.EN_ROUTE_BOOKING_ENABLED))
			.andNotExists(DSL.selectOne().from(DRIVER_JOIN_PAUSES).where(DRIVER_JOIN_PAUSES.DRIVER_ID.eq(RIDES.DRIVER_ID)))
			.and(notDrivenBy(passengerId));
	}

	private static Condition notDrivenBy(UUID passengerId) {
		return passengerId == null ? DSL.noCondition() : RIDES.DRIVER_ID.ne(passengerId);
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

	/** The switches are only read when there is a ride to say it of: a list of route alerts searches once for each. */
	private List<Section> sections(Result<? extends Record> rows) {
		boolean payOnline = !rows.isEmpty() && onlinePayment.on();
		boolean payCash = !rows.isEmpty() && cashPayment.on();
		return rows.stream().map(row -> section(row, payOnline, payCash)).toList();
	}

	/** @param payOnline whether the platform takes online payments, and {@code payCash} whether it allows cash */
	private static Section section(Record row, boolean payOnline, boolean payCash) {
		String currency = row.get(RIDES.CURRENCY);
		Long minimumRevenue = row.get(RIDES.MIN_JOURNEY_REVENUE_MINOR);
		Short minimumPassengers = row.get(RIDES.MIN_PASSENGERS);
		Offer ride = new Offer(row.get(RIDES.ID), row.get(RIDES.DRIVER_ID), row.get(RIDES.VEHICLE_ID),
				row.get(RIDES.VEHICLE_CATEGORY_CODE), row.get(RIDES.ROUTE_VERSION_ID), row.get(RIDES.DEPARTURE_AT),
				row.get(RIDES.PUBLISHED_AT), row.get(RIDES.SEATS_TOTAL),
				payCash && row.get(RIDES.CASH_ALLOWED),
				payOnline && row.get(RIDES.DIGITAL_ALLOWED), DepartureCommitment.valueOf(row.get(RIDES.DEPARTURE_COMMITMENT)),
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
