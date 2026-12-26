package com.condoride.api.ride.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.ride.application.RideRuns.Position;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.jooq.ride.tables.records.RidePositionsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;

/**
 * Which stops a ride has passed and when it reaches the others (technical design §15), from what is stored: no queries
 * and no routing here, so it can be asked while a ride is locked.
 */
final class RunEstimates {

	private final RidesRecord ride;

	private final RideStatus status;

	private final List<RideStopsRecord> stops;

	private final Set<Integer> served;

	private final RidePositionsRecord position;

	private final RideRunProperties run;

	private final Duration wait;

	private final Instant now;

	private final boolean fresh;

	private final RideStopsRecord firstPickup;

	/**
	 * @param stops in order
	 * @param served the stops where this ride collects or drops off
	 * @param firstPickupSeq where the ride starts
	 * @param position {@code null} when none is known
	 * @param wait how long the driver waits at a stop for missing passengers
	 */
	RunEstimates(RidesRecord ride, List<RideStopsRecord> stops, Set<Integer> served, int firstPickupSeq,
			RidePositionsRecord position, RideRunProperties run, Duration wait, EnRouteProperties enRoute, Instant now) {
		this.ride = ride;
		this.status = RideStatus.valueOf(ride.getStatus());
		this.stops = stops;
		this.served = served;
		this.position = position;
		this.run = run;
		this.wait = wait;
		this.now = now;
		this.fresh = position != null && !position.getRecordedAt().isBefore(now.minus(enRoute.maxLocationAge()));
		this.firstPickup = stops.stream().filter(stop -> stop.getSeq() == firstPickupSeq).findFirst().orElseThrow();
	}

	Progress progress() {
		Map<Integer, Instant> driven = driven();
		Duration delay = delay();
		List<StopProgress> views = new ArrayList<>();
		for (RideStopsRecord stop : stops) {
			boolean passed = passed(stop);
			Instant eta = null;
			boolean approximate = false;
			if (!passed && stop.getArrivedAt() == null) {
				eta = driven.get(stop.getSeq().intValue());
				approximate = eta == null || position.getLegsApproximate();
				eta = notBefore(now, eta == null ? stop.getPlannedArrivalAt().plus(delay) : eta);
			}
			views.add(new StopProgress(stop.getSeq(), stop.getPlaceId(), passed, stop.getArrivedAt(),
					stop.getDepartedAt(), eta, approximate, waitsUntil(stop)));
		}
		return new Progress(ride.getId(), status, ride.getStartedAt(), position(), List.copyOf(views));
	}

	/** The stops the vehicle still drives to or stands at, in order; before the start from the first pickup on. */
	List<RideStopsRecord> ahead() {
		return stops.stream()
			.filter(stop -> !passed(stop) && (status == RideStatus.IN_PROGRESS || stop.getSeq() >= firstPickup.getSeq()))
			.toList();
	}

	/** Left behind by the driver's word or by the position, or the vehicle has already been at a later stop. */
	private boolean passed(RideStopsRecord stop) {
		return stop.getDepartedAt() != null || beyond(stop, run, status, position) || stops.stream()
			.anyMatch(later -> later.getSeq() > stop.getSeq()
					&& (later.getArrivedAt() != null || later.getDepartedAt() != null));
	}

	static boolean beyond(RideStopsRecord stop, RideRunProperties run, RideStatus status, RidePositionsRecord position) {
		return status == RideStatus.IN_PROGRESS && position != null
				&& position.getOffsetM() > stop.getOffsetM() + run.passedBeyondM();
	}

	private Position position() {
		if (position == null) {
			return null;
		}
		LatLng point = LatLng.of(position.getLocation());
		return new Position(point.lat(), point.lng(),
				position.getHeadingDeg() == null ? null : position.getHeadingDeg().intValue(), position.getRecordedAt(),
				position.getOffsetM(), !fresh);
	}

	/** From the arrival, but never before the time the passengers were told. */
	private Instant waitsUntil(RideStopsRecord stop) {
		return stop.getArrivedAt() == null ? null
				: notBefore(stop.getPlannedDepartureAt(), stop.getArrivedAt())
					.plus(wait);
	}

	/** Arrival times by stop from the last driving times; empty when there is no fresh position to go by. */
	private Map<Integer, Instant> driven() {
		if (!fresh || position.getLegsFrom() == null || position.getLegsFrom()
			.isBefore(position.getRecordedAt().minus(run.estimateInterval().multipliedBy(2)))) {
			return Map.of();
		}
		Map<Integer, Integer> drive = new HashMap<>();
		for (int i = 0; i < position.getLegsStopSeqs().length; i++) {
			drive.put(position.getLegsStopSeqs()[i], position.getLegsDriveS()[i]);
		}
		Instant base = position.getLegsFrom();
		Map<Integer, Instant> times = new HashMap<>();
		boolean waitsAtFirst = status != RideStatus.IN_PROGRESS;
		for (RideStopsRecord stop : ahead()) {
			Integer seconds = drive.get(stop.getSeq().intValue());
			if (seconds == null) {
				break;
			}
			Instant at = base.plusSeconds(seconds);
			times.put(stop.getSeq().intValue(), at);
			if (served.contains(stop.getSeq().intValue())) {
				base = base.plus(run.stopDwell());
			}
			if (waitsAtFirst) {
				// Not under way yet: the vehicle leaves the first stop no earlier than planned.
				Instant arrived = stop.getArrivedAt() == null ? at.plus(run.stopDwell()) : now;
				base = notBefore(stop.getPlannedDepartureAt(), arrived).minusSeconds(seconds);
				waitsAtFirst = false;
			}
		}
		return times;
	}

	/** Against the plan, by the latest thing known: the position on the route or a stop. Negative when early. */
	private Duration delay() {
		if (status != RideStatus.IN_PROGRESS) {
			Duration late = Duration.between(firstPickup.getPlannedDepartureAt(), now);
			return late.isPositive() ? late : Duration.ZERO;
		}
		Instant at = Instant.MIN;
		Duration delay = Duration.ZERO;
		if (ride.getStartedAt() != null) {
			at = ride.getStartedAt();
			delay = Duration.between(firstPickup.getPlannedDepartureAt(), at);
		}
		for (RideStopsRecord stop : stops) {
			Instant seen = stop.getDepartedAt() != null ? stop.getDepartedAt() : stop.getArrivedAt();
			if (seen != null && !seen.isBefore(at)) {
				at = seen;
				delay = Duration.between(stop.getPlannedDepartureAt(), seen);
			}
		}
		if (position != null && position.getOffsetAt() != null && position.getOffsetAt().isAfter(at)) {
			delay = Duration.between(plannedAt(position.getOffsetM()), position.getOffsetAt());
		}
		return delay;
	}

	/** Between two stops in proportion to the distance. */
	private Instant plannedAt(int offsetM) {
		RideStopsRecord before = stops.getFirst();
		for (RideStopsRecord stop : stops) {
			if (stop.getOffsetM() >= offsetM) {
				int length = stop.getOffsetM() - before.getOffsetM();
				Duration leg = Duration.between(before.getPlannedArrivalAt(), stop.getPlannedArrivalAt());
				return length <= 0 ? stop.getPlannedArrivalAt()
						: before.getPlannedArrivalAt()
							.plusSeconds(leg.toSeconds() * Math.max(0, offsetM - before.getOffsetM()) / length);
			}
			before = stop;
		}
		return before.getPlannedArrivalAt();
	}

	private static Instant notBefore(Instant earliest, Instant time) {
		return time.isBefore(earliest) ? earliest : time;
	}

}
