package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteLine;
import com.condoride.api.geo.application.RoutingProvider;
import com.condoride.api.geo.application.RoutingProvider.RoutedPath;
import com.condoride.api.geo.application.RoutingProvider.Source;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.persistence.Geo;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.realtime.Realtime;
import com.condoride.api.platform.realtime.Realtime.RideChannel;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.LocationCommands.LocationBatch;
import com.condoride.api.ride.application.LocationCommands.LocationPoint;
import com.condoride.api.ride.application.RideMessages.LocationMessage;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.RunStore;
import com.condoride.jooq.ride.tables.records.RideLocationPointsRecord;
import com.condoride.jooq.ride.tables.records.RidePositionsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;
import org.locationtech.jts.geom.Point;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Takes in the positions of a driver's phone (technical design §15). Batches may repeat, overlap and arrive out of
 * order: the latest position only moves forward in time, and its offset along the route never decreases.
 *
 * <p>Three separate steps, so that nothing slow happens under a lock: store the position (which does not lock the
 * ride), mark stops as passed (with the ride locked, only when there are any), ask the road network for the driving
 * times ahead (no transaction at all).
 */
@Service
public class DriverLocations {

	/** On top of what the greatest speed allows: GPS noise and the clock of the phone. */
	private static final int REACH_SLACK_M = 500;

	private final RideStore rides;

	private final RunStore runs;

	private final RunningRides running;

	private final RouteCatalog routes;

	private final PlaceCatalog places;

	private final RoutingProvider routing;

	private final Realtime realtime;

	private final RateLimiter limiter;

	private final RideRunProperties run;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	DriverLocations(RideStore rides, RunStore runs, RunningRides running, RouteCatalog routes, PlaceCatalog places,
			RoutingProvider routing, Realtime realtime, RateLimiter limiter, RideRunProperties run,
			TransactionTemplate tx, Clock clock, Tally tally) {
		this.rides = rides;
		this.runs = runs;
		this.running = running;
		this.routes = routes;
		this.places = places;
		this.routing = routing;
		this.realtime = realtime;
		this.limiter = limiter;
		this.run = run;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
	}

	/** Points that do not count are ignored without an error: the phone cannot do anything about them. */
	public void report(UUID driverId, LocationBatch batch) {
		limiter.hit("driver-location:" + driverId, run.locationsPerDriver());
		RidesRecord ride = rides.find(batch.rideId())
			.filter(row -> row.getDriverId().equals(driverId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (!RunningRides.running(ride)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notRunning");
		}
		Instant now = clock.instant();
		List<LocationPoint> points = usable(ride, batch.points(), now);
		if (points.isEmpty()) {
			count(false);
			return;
		}
		List<RideStopsRecord> stops = rides.stops(List.of(ride.getId())).get(ride.getId());
		RouteLine line = RideStatus.valueOf(ride.getStatus()) == RideStatus.IN_PROGRESS
				? routes.line(ride.getRouteVersionId()) : null;
		Outcome outcome = tx.execute(status -> store(ride, stops, line, points, now));
		count(outcome.moved());
		if (outcome.position() == null) {
			return;
		}
		passStops(ride, stops, outcome);
		if (outcome.moved()) {
			LatLng point = LatLng.of(outcome.position().getLocation());
			Short heading = outcome.position().getHeadingDeg();
			realtime.toRide(ride.getId(), RideChannel.LOCATION, new LocationMessage(point.lat(), point.lng(),
					heading == null ? null : heading.intValue(), outcome.position().getRecordedAt()));
		}
		if (outcome.estimate()) {
			estimate(ride.getId(), outcome.position());
		}
	}

	/** @param moved whether the batch brought a newer position */
	private void count(boolean moved) {
		tally.count("condoride.locations", "outcome", moved ? "moved" : "ignored");
	}

	/** Oldest first, without points from the future, from before boarding opened, or too old. */
	private List<LocationPoint> usable(RidesRecord ride, List<LocationPoint> points, Instant now) {
		Instant oldest = now.minus(run.pointsMaxAge());
		Instant from = ride.getReadyAt() != null && ride.getReadyAt().isAfter(oldest) ? ride.getReadyAt() : oldest;
		return points.stream()
			.filter(point -> !point.recordedAt().isBefore(from)
					&& !point.recordedAt().isAfter(now.plus(run.pointsMaxAhead())))
			// A phone whose clock is ahead must not make its position look fresh for longer.
			.map(point -> point.recordedAt().isAfter(now) ? at(point, now) : at(point, point.recordedAt()))
			.sorted(Comparator.comparing(LocationPoint::recordedAt))
			.toList();
	}

	/** Microseconds, as stored, so that a repeated point is recognised. */
	private static LocationPoint at(LocationPoint point, Instant time) {
		return new LocationPoint(point.lat(), point.lng(), time.truncatedTo(ChronoUnit.MICROS), point.headingDeg(),
				point.speedMps(), point.accuracyM());
	}

	/** @param line {@code null} before the ride starts: the way to the first stop says nothing about the route */
	private Outcome store(RidesRecord ride, List<RideStopsRecord> stops, RouteLine line, List<LocationPoint> points,
			Instant now) {
		RidePositionsRecord known = runs.lockPosition(ride.getId()).orElse(null);
		// Read again: a ride that ended in the meantime has forgotten its position, and must not get a new one.
		if (rides.find(ride.getId()).filter(RunningRides::running).isEmpty()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notRunning");
		}
		appendTrail(ride, points);
		int offset = Math.max(known == null ? 0 : known.getOffsetM(), leftBehind(stops));
		Instant offsetAt = known == null ? null : known.getOffsetAt();
		Map<Integer, Instant> passed = new TreeMap<>();
		LocationPoint latest = null;
		for (LocationPoint point : points) {
			if (known != null && !point.recordedAt().isAfter(known.getRecordedAt())
					|| point.accuracyM() != null && point.accuracyM() > run.maxAccuracyM()) {
				continue;
			}
			latest = point;
			if (line == null || ride.getStartedAt() != null && point.recordedAt().isBefore(ride.getStartedAt())) {
				continue;
			}
			Instant since = offsetAt != null ? offsetAt : ride.getStartedAt();
			Integer located = line
				.locate(new LatLng(point.lat(), point.lng()), offset, reach(offset, since, point.recordedAt()),
						run.lineDistanceM())
				.orElse(null);
			if (located != null) {
				offset = Math.max(offset, located);
				offsetAt = point.recordedAt();
				for (RideStopsRecord stop : stops) {
					if (offset > stop.getOffsetM() + run.passedBeyondM()) {
						passed.putIfAbsent(stop.getSeq().intValue(), point.recordedAt());
					}
				}
			}
		}
		if (latest == null) {
			// Still answers for stops an earlier batch could not mark.
			return new Outcome(known, passed, false, false);
		}
		boolean estimate = known == null || known.getLegsRequestedAt() == null
				|| !known.getLegsRequestedAt().isAfter(now.minus(run.estimateInterval()));
		RidePositionsRecord position = new RidePositionsRecord().setRideId(ride.getId())
			.setRecordedAt(latest.recordedAt())
			.setLocation(Geo.point(latest.lat(), latest.lng()))
			.setHeadingDeg(latest.headingDeg() == null ? null : (short) Math.round(latest.headingDeg()))
			.setOffsetM(offset)
			.setOffsetAt(offsetAt);
		if (estimate) {
			position.setLegsRequestedAt(now);
		}
		runs.savePosition(position);
		return new Outcome(position, passed, true, estimate);
	}

	/** How far the vehicle can have come: keeps one bad point from marking stops that are far ahead. */
	private int reach(int offset, Instant since, Instant at) {
		if (since == null) {
			return Integer.MAX_VALUE;
		}
		long seconds = Math.max(0, Duration.between(since, at).toSeconds());
		return (int) Math.min(Integer.MAX_VALUE, offset + REACH_SLACK_M + seconds * run.maxSpeedMps());
	}

	private static int leftBehind(List<RideStopsRecord> stops) {
		return stops.stream()
			.filter(stop -> stop.getDepartedAt() != null)
			.mapToInt(RideStopsRecord::getOffsetM)
			.max()
			.orElse(0);
	}

	private void appendTrail(RidesRecord ride, List<LocationPoint> points) {
		Duration interval = run.trailInterval();
		List<Instant> kept = new ArrayList<>(runs.trailTimes(ride.getId(),
				points.getFirst().recordedAt().minus(interval), points.getLast().recordedAt().plus(interval)));
		List<RideLocationPointsRecord> added = new ArrayList<>();
		for (LocationPoint point : points) {
			if (kept.stream()
				.anyMatch(time -> Duration.between(time, point.recordedAt()).abs().compareTo(interval) < 0)) {
				continue;
			}
			kept.add(point.recordedAt());
			added.add(new RideLocationPointsRecord().setRideId(ride.getId())
				.setDriverId(ride.getDriverId())
				.setRecordedAt(point.recordedAt())
				.setLocation(Geo.point(point.lat(), point.lng()))
				.setSpeedMps(point.speedMps() == null ? null : point.speedMps().floatValue())
				.setAccuracyM(point.accuracyM() == null ? null : point.accuracyM().floatValue()));
		}
		if (!added.isEmpty()) {
			runs.appendTrail(added);
		}
	}

	private void passStops(RidesRecord ride, List<RideStopsRecord> stops, Outcome outcome) {
		RideStatus status = RideStatus.valueOf(ride.getStatus());
		List<RideStopsRecord> passed = stops.stream()
			.filter(stop -> stop.getDepartedAt() == null
					&& RunEstimates.beyond(stop, run, status, outcome.position()))
			.toList();
		if (passed.isEmpty()) {
			return;
		}
		tx.executeWithoutResult(transaction -> {
			boolean underWay = rides.lock(ride.getId())
				.filter(row -> RideStatus.valueOf(row.getStatus()) == RideStatus.IN_PROGRESS)
				.isPresent();
			if (underWay) {
				passed.forEach(stop -> running.departed(ride.getId(), stop.getSeq(), outcome.passed()
					.getOrDefault(stop.getSeq().intValue(), outcome.position().getRecordedAt())));
			}
		});
	}

	/** Driving times from the position through every stop ahead; without OSRM they come from straight lines. */
	private void estimate(UUID rideId, RidePositionsRecord position) {
		RidesRecord ride = rides.find(rideId).orElseThrow();
		List<RideStopsRecord> ahead = running.estimates(List.of(ride)).get(rideId).ahead();
		if (ahead.isEmpty() || !RunningRides.running(ride)) {
			return;
		}
		Map<UUID, StopPlace> stopPlaces = places.findAll(ahead.stream().map(RideStopsRecord::getPlaceId).toList());
		List<Point> waypoints = new ArrayList<>();
		waypoints.add((Point) position.getLocation());
		ahead.forEach(stop -> waypoints.add(stopPlaces.get(stop.getPlaceId()).location().toPoint()));
		RoutedPath path = routing.route(waypoints);
		Integer[] seqs = new Integer[ahead.size()];
		Integer[] seconds = new Integer[ahead.size()];
		int total = 0;
		for (int i = 0; i < seqs.length; i++) {
			total += path.legs().get(i).durationS();
			seqs[i] = ahead.get(i).getSeq().intValue();
			seconds[i] = total;
		}
		runs.saveLegs(rideId, position.getRecordedAt(), seqs, seconds, path.source() == Source.STRAIGHT_LINE);
	}

	/**
	 * @param position after this batch, or {@code null} when there is still none
	 * @param passed when the vehicle was first seen beyond a stop, for stops this batch went past
	 * @param moved whether this batch had something newer
	 * @param estimate whether this batch is the one that asks for new driving times
	 */
	private record Outcome(RidePositionsRecord position, Map<Integer, Instant> passed, boolean moved,
			boolean estimate) {
	}

}
