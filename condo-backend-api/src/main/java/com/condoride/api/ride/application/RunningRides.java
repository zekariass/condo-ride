package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.realtime.Realtime;
import com.condoride.api.platform.realtime.Realtime.RideChannel;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideEvents.RideStopPassed;
import com.condoride.api.ride.application.RideMessages.StatusMessage;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.RunStore;
import com.condoride.jooq.ride.tables.records.RidePositionsRecord;
import com.condoride.jooq.ride.tables.records.RideServiceLocationsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rides on their way. {@link #progress} reads the database only, so a caller may hold a ride's lock: driving times are
 * computed when a position arrives ({@link DriverLocations}), never when somebody asks.
 */
@Service
class RunningRides implements RideRuns {

	private static final Set<RideStatus> RUNNING = Set.of(RideStatus.READY_TO_DEPART, RideStatus.IN_PROGRESS);

	private final RideStore rides;

	private final RunStore runs;

	private final RideHistory history;

	private final Realtime realtime;

	private final ApplicationEventPublisher events;

	private final RideRunProperties run;

	private final EnRouteProperties enRoute;

	private final RideRules rules;

	private final Clock clock;

	RunningRides(RideStore rides, RunStore runs, RideHistory history, Realtime realtime,
			ApplicationEventPublisher events, RideRunProperties run, EnRouteProperties enRoute, RideRules rules,
			Clock clock) {
		this.rides = rides;
		this.runs = runs;
		this.history = history;
		this.realtime = realtime;
		this.events = events;
		this.run = run;
		this.enRoute = enRoute;
		this.rules = rules;
		this.clock = clock;
	}

	static boolean running(RidesRecord ride) {
		return RUNNING.contains(RideStatus.valueOf(ride.getStatus()));
	}

	@Override
	public Map<UUID, Progress> progress(Collection<UUID> rideIds) {
		if (rideIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Progress> progress = new HashMap<>();
		estimates(rides.findAll(rideIds).stream().filter(RunningRides::running).toList())
			.forEach((id, estimates) -> progress.put(id, estimates.progress()));
		return progress;
	}

	/** By ride id, for rides in any status. */
	Map<UUID, RunEstimates> estimates(List<RidesRecord> found) {
		if (found.isEmpty()) {
			return Map.of();
		}
		Instant now = clock.instant();
		List<UUID> ids = found.stream().map(RidesRecord::getId).toList();
		Map<UUID, List<RideStopsRecord>> stops = rides.stops(ids);
		Map<UUID, List<RideServiceLocationsRecord>> locations = rides.serviceLocations(ids);
		Map<UUID, RidePositionsRecord> positions = runs.positions(ids, now.minus(run.positionTtl()));
		Function<String, Duration> waiting = rules.waiting();
		Map<UUID, RunEstimates> estimates = new HashMap<>();
		for (RidesRecord ride : found) {
			List<RideStopsRecord> rideStops = stops.get(ride.getId());
			Set<UUID> served = new HashSet<>();
			locations.get(ride.getId()).forEach(location -> served.add(location.getPlaceId()));
			Set<Integer> servedSeqs = new HashSet<>();
			rideStops.stream()
				.filter(stop -> served.contains(stop.getPlaceId()))
				.forEach(stop -> servedSeqs.add(stop.getSeq().intValue()));
			estimates.put(ride.getId(),
					new RunEstimates(ride, rideStops, servedSeqs, firstPickup(rideStops, locations.get(ride.getId())),
							running(ride) ? positions.get(ride.getId()) : null, run,
							waiting.apply(ride.getVehicleCategoryCode()), enRoute, now));
		}
		return estimates;
	}

	/** Where the ride starts: the first stop at which it collects. */
	int firstPickup(UUID rideId) {
		return firstPickup(rides.stops(List.of(rideId)).get(rideId),
				rides.serviceLocations(List.of(rideId)).get(rideId));
	}

	private static int firstPickup(List<RideStopsRecord> stops, List<RideServiceLocationsRecord> locations) {
		Set<UUID> pickups = new HashSet<>();
		locations.stream()
			.filter(RideServiceLocationsRecord::getPickupEnabled)
			.forEach(location -> pickups.add(location.getPlaceId()));
		return stops.stream().filter(stop -> pickups.contains(stop.getPlaceId())).findFirst().orElseThrow().getSeq();
	}

	/** {@code INVALID_STATE} for a ride that is not running, {@code NOT_FOUND} for a stop it does not have. */
	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void arrived(UUID rideId, int stopSeq, Instant at) {
		RidesRecord ride = require(rideId, stopSeq, RUNNING);
		if (rides.arrive(rideId, stopSeq, at)) {
			announce(ride, stopSeq, at);
		}
	}

	/** {@code INVALID_STATE} unless the ride is IN_PROGRESS: the first stop is left by starting the ride. */
	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void departed(UUID rideId, int stopSeq, Instant at) {
		RidesRecord ride = require(rideId, stopSeq, Set.of(RideStatus.IN_PROGRESS));
		for (int seq : rides.depart(rideId, stopSeq, at)) {
			events.publishEvent(new RideStopPassed(Ids.newId(), rideId, seq, at));
			announce(ride, seq, at);
		}
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void complete(UUID rideId, UUID driverId, Instant at) {
		RidesRecord ride = rides.lock(rideId)
			.filter(row -> row.getDriverId().equals(driverId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (RideStatus.valueOf(ride.getStatus()) != RideStatus.IN_PROGRESS) {
			throw new ApiException(ErrorCode.INVALID_STATE);
		}
		history.completed(ride, at);
	}

	private void announce(RidesRecord ride, int stopSeq, Instant at) {
		realtime.toRide(ride.getId(), RideChannel.STATUS,
				new StatusMessage(ride.getId(), RideStatus.valueOf(ride.getStatus()), stopSeq, at));
	}

	/** Locked again, which costs nothing when the caller has done it and keeps the order when it has not. */
	private RidesRecord require(UUID rideId, int stopSeq, Set<RideStatus> statuses) {
		RidesRecord ride = rides.lock(rideId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!statuses.contains(RideStatus.valueOf(ride.getStatus()))) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notRunning");
		}
		if (rides.stops(List.of(rideId)).get(rideId).stream().noneMatch(stop -> stop.getSeq() == stopSeq)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		return ride;
	}

}
