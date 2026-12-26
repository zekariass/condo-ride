package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.driver.application.DriverNames;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.realtime.RideTopicAccess;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.LiveViews.AdminLiveRide;
import com.condoride.api.ride.application.LiveViews.AdminLiveRides;
import com.condoride.api.ride.application.LiveViews.AdminRide;
import com.condoride.api.ride.application.LiveViews.AdminRideDriver;
import com.condoride.api.ride.application.LiveViews.Attention;
import com.condoride.api.ride.application.LiveViews.LivePosition;
import com.condoride.api.ride.application.LiveViews.LiveStop;
import com.condoride.api.ride.application.LiveViews.RideLive;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideViews.RideRoute;
import com.condoride.api.ride.application.RideViews.RideVehicle;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.RideStore.Position;
import com.condoride.jooq.ride.tables.records.RideSegmentsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.stereotype.Service;

/**
 * Following rides: one ride for its driver and its passengers, by polling or over the WebSocket topics with the same
 * rule, and all of them for operations.
 */
@Service
public class LiveRides implements RideTopicAccess {

	/** More rides at the same time than the pilot will see; the list has no pages because a map shows them together. */
	private static final int MAX_LIVE = 500;

	private static final Set<RideStatus> ENDED = EnumSet.of(RideStatus.COMPLETED, RideStatus.CANCELLED,
			RideStatus.NOT_OPERATED);

	private final RideStore rides;

	private final RunningRides running;

	private final RidePassengers passengers;

	private final RouteCatalog routes;

	private final PlaceCatalog places;

	private final Vehicles vehicles;

	private final DriverNames drivers;

	private final RateLimiter limiter;

	private final RideRunProperties run;

	private final RideRules rules;

	private final Clock clock;

	LiveRides(RideStore rides, RunningRides running, RidePassengers passengers, RouteCatalog routes,
			PlaceCatalog places, Vehicles vehicles, DriverNames drivers, RateLimiter limiter, RideRunProperties run,
			RideRules rules, Clock clock) {
		this.rides = rides;
		this.running = running;
		this.passengers = passengers;
		this.routes = routes;
		this.places = places;
		this.vehicles = vehicles;
		this.drivers = drivers;
		this.limiter = limiter;
		this.run = run;
		this.rules = rules;
		this.clock = clock;
	}

	@Override
	public boolean mayFollow(UUID rideId, UUID userId) {
		return rides.find(rideId).filter(ride -> mayFollow(ride, userId)).isPresent();
	}

	private boolean mayFollow(RidesRecord ride, UUID userId) {
		return ride.getDriverId().equals(userId) || passengers.mayFollow(ride.getId(), userId);
	}

	/** {@code NOT_FOUND} for everybody who has nothing to do with the ride. */
	public RideLive live(UUID userId, UUID rideId) {
		limiter.hit("ride-live:" + userId, run.livePerUser());
		RidesRecord ride = rides.find(rideId)
			.filter(row -> mayFollow(row, userId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		RideStatus status = RideStatus.valueOf(ride.getStatus());
		int waitMinutes = (int) rules.waiting().apply(ride.getVehicleCategoryCode()).toMinutes();
		if (ENDED.contains(status)) {
			return new RideLive(rideId, status, ride.getStartedAt(), null, List.of(), waitMinutes, clock.instant());
		}
		Progress progress = running.estimates(List.of(ride)).get(rideId).progress();
		return new RideLive(rideId, status, ride.getStartedAt(), LivePosition.of(progress.position()),
				stops(progress, rides.stops(List.of(rideId)).get(rideId), stopPlaces(List.of(progress))),
				waitMinutes, clock.instant());
	}

	/** @param routeId with all its versions; {@code null} like the other filters for any */
	public CursorPage<AdminRide> list(RideStatus status, UUID routeId, Instant from, Instant to, String cursor,
			Integer limit) {
		int size = Cursors.limit(limit);
		List<RidesRecord> rows = rides.search(status, routeId == null ? null : routes.versions(routeId), from, to,
				Position.of(cursor), size + 1);
		if (rows.size() <= size) {
			return CursorPage.last(admin(rows));
		}
		List<RidesRecord> items = rows.subList(0, size);
		RidesRecord last = items.getLast();
		return new CursorPage<>(admin(items),
				new Position(last.getDepartureAt(), last.getId()).cursor());
	}

	/** By ride id, in any status; unknown ids are left out. */
	public Map<UUID, AdminRide> findAll(Collection<UUID> rideIds) {
		return admin(rides.findAll(rideIds)).stream().collect(Collectors.toMap(AdminRide::id, ride -> ride));
	}

	/** READY_TO_DEPART and IN_PROGRESS, soonest departure first. */
	public AdminLiveRides running() {
		Instant now = clock.instant();
		List<RidesRecord> rows = rides.running(MAX_LIVE);
		List<AdminRide> views = admin(rows);
		Map<UUID, Progress> progress = new HashMap<>();
		running.estimates(rows).forEach((id, estimates) -> progress.put(id, estimates.progress()));
		Map<UUID, List<RideStopsRecord>> stops = rows.isEmpty() ? Map.of() : rides.stops(progress.keySet());
		Map<UUID, StopPlace> stopPlaces = stopPlaces(progress.values().stream().toList());
		return new AdminLiveRides(views.stream().map(view -> {
			Progress ride = progress.get(view.id());
			LiveStop next = stops(ride, stops.get(view.id()), stopPlaces).stream()
				.filter(stop -> !stop.passed())
				.findFirst()
				.orElse(null);
			return new AdminLiveRide(view, LivePosition.of(ride.position()), next, delayMinutes(next),
					attention(view, ride, now));
		}).toList(), now);
	}

	private static int delayMinutes(LiveStop next) {
		if (next == null) {
			return 0;
		}
		Instant expected = next.eta() != null ? next.eta() : next.arrivedAt();
		return expected == null ? 0 : (int) Math.max(0, Duration.between(next.plannedAt(), expected).toMinutes());
	}

	private Attention attention(AdminRide ride, Progress progress, Instant now) {
		if (ride.status() != RideStatus.IN_PROGRESS) {
			return ride.departureAt().isBefore(now.minus(run.lateStartAfter())) ? Attention.LATE_START : null;
		}
		if (ride.arrivalAt().isBefore(now.minus(run.overdueAfter()))) {
			return Attention.OVERDUE;
		}
		Instant seen = progress.position() != null ? progress.position().recordedAt() : ride.startedAt();
		return seen == null || seen.isBefore(now.minus(run.stalePositionAfter())) ? Attention.STALE_POSITION : null;
	}

	private Map<UUID, StopPlace> stopPlaces(List<Progress> rides) {
		return places.findAll(rides.stream()
			.flatMap(ride -> ride.stops().stream())
			.map(StopProgress::placeId)
			.collect(Collectors.toSet()));
	}

	private static List<LiveStop> stops(Progress progress, List<RideStopsRecord> planned,
			Map<UUID, StopPlace> stopPlaces) {
		Map<Integer, Instant> times = planned.stream()
			.collect(Collectors.toMap(stop -> stop.getSeq().intValue(), RideStopsRecord::getPlannedArrivalAt));
		return progress.stops().stream().map(stop -> {
			StopPlace place = stopPlaces.get(stop.placeId());
			return new LiveStop(stop.seq(), stop.placeId(), place.nameEn(), place.nameAm(), place.location(),
					times.get(stop.seq()), stop.eta(), stop.approximate(), stop.arrivedAt(), stop.departedAt(),
					stop.passed(), stop.waitsUntil());
		}).toList();
	}

	/** Same order. */
	private List<AdminRide> admin(List<RidesRecord> rows) {
		if (rows.isEmpty()) {
			return List.of();
		}
		Map<UUID, List<RideSegmentsRecord>> segments = rides.segments(rows.stream().map(RidesRecord::getId).toList());
		Map<UUID, RouteVersion> versions = routes
			.findAll(rows.stream().map(RidesRecord::getRouteVersionId).collect(Collectors.toSet()));
		Map<UUID, String> names = drivers
			.firstNames(rows.stream().map(RidesRecord::getDriverId).collect(Collectors.toSet()));
		Map<UUID, RideVehicle> byVehicle = rows.stream()
			.map(RidesRecord::getVehicleId)
			.distinct()
			.collect(Collectors.toMap(id -> id, id -> RideVehicle.of(vehicles.find(id).orElseThrow())));
		return rows.stream()
			.map(ride -> new AdminRide(ride.getId(), RideStatus.valueOf(ride.getStatus()),
					RideRoute.of(versions.get(ride.getRouteVersionId()).route()),
					new AdminRideDriver(ride.getDriverId(), Objects.requireNonNullElse(names.get(ride.getDriverId()), "")),
					byVehicle.get(ride.getVehicleId()), ride.getDepartureAt(), ride.getArrivalAt(), ride.getStartedAt(),
					ride.getCompletedAt(), ride.getSeatsTotal(),
					segments.get(ride.getId()).stream().mapToInt(RideSegmentsRecord::getSeatsReserved).max().orElse(0),
					DepartureCommitment.valueOf(ride.getDepartureCommitment()), ride.getEnRouteBookingEnabled()))
			.toList();
	}

}
