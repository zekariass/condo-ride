package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.payment.application.CashPayment;
import com.condoride.api.payment.application.OnlinePayment;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.api.ride.application.RideViews.DriverRide;
import com.condoride.api.ride.application.RideViews.NextRide;
import com.condoride.api.ride.application.RideViews.RideRoute;
import com.condoride.api.ride.application.RideViews.RideSegment;
import com.condoride.api.ride.application.RideViews.RideStop;
import com.condoride.api.ride.application.RideViews.RideVehicle;
import com.condoride.api.ride.application.RideViews.Schedule;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.jooq.ride.tables.records.RecurringSchedulesRecord;
import com.condoride.jooq.ride.tables.records.RideSegmentsRecord;
import com.condoride.jooq.ride.tables.records.RideServiceLocationsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.stereotype.Component;

/** Builds what the driver sees from the stored rows, with one query per table however many rows there are. */
@Component
class DriverRideViews {

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private final RideStore store;

	private final RouteCatalog routes;

	private final Vehicles vehicles;

	private final RideRunProperties run;

	private final Clock clock;

	private final OnlinePayment onlinePayment;

	private final CashPayment cashPayment;

	DriverRideViews(RideStore store, RouteCatalog routes, Vehicles vehicles, RideRunProperties run,
			OnlinePayment onlinePayment, CashPayment cashPayment, Clock clock) {
		this.cashPayment = cashPayment;
		this.onlinePayment = onlinePayment;
		this.run = run;
		this.store = store;
		this.routes = routes;
		this.vehicles = vehicles;
		this.clock = clock;
	}

	DriverRide ride(RidesRecord ride) {
		return rides(List.of(ride)).getFirst();
	}

	/** Same order. */
	List<DriverRide> rides(List<RidesRecord> rides) {
		if (rides.isEmpty()) {
			return List.of();
		}
		List<UUID> ids = rides.stream().map(RidesRecord::getId).toList();
		Map<UUID, List<RideStopsRecord>> stops = store.stops(ids);
		Map<UUID, List<RideServiceLocationsRecord>> locations = store.serviceLocations(ids);
		Map<UUID, List<RideSegmentsRecord>> segments = store.segments(ids);
		Map<UUID, RouteVersion> versions = routes
			.findAll(rides.stream().map(RidesRecord::getRouteVersionId).collect(Collectors.toSet()));
		Map<UUID, RideVehicle> byVehicle = vehicles(rides.stream().map(RidesRecord::getVehicleId));
		boolean payOnline = onlinePayment.on();
		boolean payCash = cashPayment.on();
		return rides.stream()
			.map(ride -> ride(ride, versions.get(ride.getRouteVersionId()), byVehicle.get(ride.getVehicleId()),
					stops.get(ride.getId()), locations.get(ride.getId()), segments.get(ride.getId()), payOnline, payCash))
			.toList();
	}

	private DriverRide ride(RidesRecord ride, RouteVersion version, RideVehicle vehicle,
			List<RideStopsRecord> stops, List<RideServiceLocationsRecord> locations, List<RideSegmentsRecord> segments,
			boolean payOnline, boolean payCash) {
		Map<UUID, RideServiceLocationsRecord> served = locations.stream()
			.collect(Collectors.toMap(RideServiceLocationsRecord::getPlaceId, Function.identity()));
		Map<UUID, RouteCatalog.Stop> places = version.stops()
			.stream()
			.collect(Collectors.toMap(RouteCatalog.Stop::placeId, Function.identity()));
		List<RideStop> stopViews = stops.stream().map(stop -> {
			RouteCatalog.Stop place = places.get(stop.getPlaceId());
			RideServiceLocationsRecord location = served.get(stop.getPlaceId());
			return new RideStop(stop.getSeq(), stop.getPlaceId(), place.nameEn(), place.nameAm(),
					stop.getPlannedArrivalAt(), stop.getPlannedDepartureAt(),
					location != null && location.getPickupEnabled(), location != null && location.getDropoffEnabled(),
					stop.getArrivedAt(), stop.getDepartedAt());
		}).toList();
		List<RideSegment> segmentViews = segments.stream()
			.map(segment -> new RideSegment(segment.getSeq(), segment.getStartSeq(), segment.getEndSeq(),
					segment.getCapacitySeats(), segment.getSeatsReserved()))
			.toList();
		RideStatus status = RideStatus.valueOf(ride.getStatus());
		Instant now = clock.instant();
		boolean conditional = DepartureCommitment.valueOf(ride.getDepartureCommitment()) == DepartureCommitment.CONDITIONAL;
		return new DriverRide(ride.getId(), status, RideRoute.of(version.route()),
				ride.getRouteVersionId(), vehicle, ride.getDepartureAt(), ride.getArrivalAt(), ride.getBookingCutoffAt(),
				ride.getSeatsTotal(), segmentViews.stream().mapToInt(RideSegment::seatsReserved).max().orElse(0),
				stopViews, segmentViews, paymentMethods(payCash && ride.getCashAllowed(), payOnline && ride.getDigitalAllowed()),
				ride.getEnRouteBookingEnabled(), ride.getBlockPickupEnabled(), DepartureCommitment.valueOf(ride.getDepartureCommitment()),
				ride.getMinPassengers() == null ? null : ride.getMinPassengers().intValue(),
				ride.getMinJourneyRevenueMinor() == null ? null
						: new Money(ride.getMinJourneyRevenueMinor(), ride.getCurrency()),
				ride.getConditionalDeadlineAt(), new Money(ride.getFullRouteFareMinor(), ride.getCurrency()),
				ride.getScheduleId(), ride.getOccurrenceDate(), ride.getPublishedAt(), ride.getCancelReason(),
				ride.getStartedAt(), ride.getCompletedAt(), conditional ? ride.getOperateAnywayAt() != null : null,
				run.mayGetReady(status, ride.getDepartureAt(), now), run.mayStart(status, ride.getDepartureAt(), now));
	}

	Schedule schedule(RecurringSchedulesRecord schedule) {
		return schedules(List.of(schedule)).getFirst();
	}

	/** Same order. */
	List<Schedule> schedules(List<RecurringSchedulesRecord> schedules) {
		if (schedules.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<RidesRecord>> next = store
			.nextOfSchedules(schedules.stream().map(RecurringSchedulesRecord::getId).toList(), clock.instant());
		Map<UUID, RouteVersion> versions = routes.findAll(
				schedules.stream().map(RecurringSchedulesRecord::getRouteVersionId).collect(Collectors.toSet()));
		Map<UUID, RideVehicle> byVehicle = vehicles(schedules.stream().map(RecurringSchedulesRecord::getVehicleId));
		boolean payOnline = onlinePayment.on();
		boolean payCash = cashPayment.on();
		return schedules.stream()
			.map(row -> new Schedule(row.getId(), ScheduleStatus.valueOf(row.getStatus()),
					RideRoute.of(versions.get(row.getRouteVersionId()).route()), row.getRouteVersionId(),
					byVehicle.get(row.getVehicleId()), days(row.getDaysOfWeek()),
					HH_MM.format(row.getDepartureLocalTime()), row.getSeatsOffered(),
					paymentMethods(payCash && row.getCashAllowed(), payOnline && row.getDigitalAllowed()),
					row.getEnRouteBookingEnabled(),
					row.getBlockPickupEnabled(),
					row.getBookingCutoffMinutes(), row.getValidFrom(), row.getValidUntil(), row.getPairedScheduleId(),
					next.getOrDefault(row.getId(), List.of())
						.stream()
						.map(ride -> new NextRide(ride.getId(), ride.getDepartureAt(),
								RideStatus.valueOf(ride.getStatus())))
						.toList(),
					row.getLastSkipReason()))
			.toList();
	}

	private Map<UUID, RideVehicle> vehicles(Stream<UUID> ids) {
		Map<UUID, RideVehicle> views = new HashMap<>();
		ids.distinct().forEach(id -> views.put(id, RideVehicle.of(vehicles.find(id).orElseThrow())));
		return views;
	}

	private static List<PaymentMethod> paymentMethods(boolean cash, boolean digital) {
		List<PaymentMethod> methods = new ArrayList<>();
		if (cash) {
			methods.add(PaymentMethod.CASH);
		}
		if (digital) {
			methods.add(PaymentMethod.GATEWAY);
		}
		return List.copyOf(methods);
	}

	/** ISO weekdays from the stored bits (bit 0 = Monday). */
	static List<Integer> days(short mask) {
		return Arrays.stream(DayOfWeek.values()).filter(day -> runsOn(mask, day)).map(DayOfWeek::getValue).toList();
	}

	static boolean runsOn(short mask, DayOfWeek day) {
		return (mask & 1 << (day.getValue() - 1)) != 0;
	}

	static short mask(Collection<Integer> isoDays) {
		return (short) isoDays.stream().mapToInt(day -> 1 << (day - 1)).reduce(0, (a, b) -> a | b);
	}

}
