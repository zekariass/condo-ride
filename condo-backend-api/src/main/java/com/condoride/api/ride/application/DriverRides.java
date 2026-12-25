package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.application.PublishEligibility.Eligibility;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.JourneyFares.Fare;
import com.condoride.api.ride.application.PublishRules.Policy;
import com.condoride.api.ride.application.RideCommands.NewRide;
import com.condoride.api.ride.application.RideCommands.RideDraft;
import com.condoride.api.ride.application.RidePublisher.Offer;
import com.condoride.api.ride.application.RideTypes.Scope;
import com.condoride.api.ride.application.RideViews.DriverRide;
import com.condoride.api.ride.application.RideViews.Estimate;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.api.ride.infrastructure.RideStore.Position;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** A driver's own rides (API specification §2.5, §3.10). Somebody else's ride is {@code NOT_FOUND}. */
@Service
public class DriverRides {

	private final PublishEligibility eligibility;

	private final RouteCatalog routes;

	private final PublishRules rules;

	private final JourneyFares fares;

	private final RidePublisher publisher;

	private final RideHistory history;

	private final RideStore rides;

	private final DriverRideViews views;

	private final TransactionTemplate tx;

	private final Clock clock;

	DriverRides(PublishEligibility eligibility, RouteCatalog routes, PublishRules rules, JourneyFares fares,
			RidePublisher publisher, RideHistory history, RideStore rides, DriverRideViews views, TransactionTemplate tx,
			Clock clock) {
		this.eligibility = eligibility;
		this.routes = routes;
		this.rules = rules;
		this.fares = fares;
		this.publisher = publisher;
		this.history = history;
		this.rides = rides;
		this.views = views;
		this.tx = tx;
		this.clock = clock;
	}

	/** The publish rules apply, except the overlap with the driver's or the vehicle's other rides. Stores nothing. */
	public Estimate estimate(UUID driverId, RideDraft draft) {
		Instant departureAt = stored(draft.departureAt());
		rules.requireDeparture(departureAt);
		JourneyPlan plan = rules.plan(
				eligibility.check(driverId, draft.vehicleId(), PublishRules.addisDay(departureAt)),
				routes.find(draft.routeVersionId()).orElse(null), departureAt, draft.seatsOffered(),
				draft.serviceLocations());
		Fare fare = fares.of(plan);
		return new Estimate(plan.stops(), plan.arrivalAt(), fare.perSeatFullRoute(), fare.sections(),
				fare.fullOccupancy());
	}

	public DriverRide publish(UUID driverId, NewRide request) {
		rules.requirePaymentMethods(request.paymentMethods());
		int cutoff = rules.bookingCutoffMinutes(request.bookingCutoffMinutes());
		Instant departureAt = stored(request.departureAt());
		rules.requireDeparture(departureAt);
		return tx.execute(status -> {
			Eligibility locked = eligibility.lockAndCheck(driverId, request.vehicleId(),
					PublishRules.addisDay(departureAt));
			JourneyPlan plan = rules.plan(locked, routes.find(request.routeVersionId()).orElse(null), departureAt,
					request.seatsOffered(), request.serviceLocations());
			Policy policy = rules.policy(request.departureCommitment(), request.minimumPassengers(),
					request.minimumJourneyRevenue(),
					request.conditionalDeadlineAt() == null ? null : stored(request.conditionalDeadlineAt()),
					departureAt, plan.seats());
			UUID rideId = publisher.publish(driverId, plan, new Offer(true, false,
					!Boolean.FALSE.equals(request.enRouteBookingEnabled()), cutoff, policy, null, null));
			return views.ride(rides.find(rideId).orElseThrow());
		});
	}

	public CursorPage<DriverRide> list(UUID driverId, Scope scope, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		List<RidesRecord> rows = rides.page(driverId, scope == Scope.UPCOMING, clock.instant(), position(cursor),
				size + 1);
		if (rows.size() <= size) {
			return CursorPage.last(views.rides(rows));
		}
		List<RidesRecord> items = rows.subList(0, size);
		RidesRecord last = items.getLast();
		return new CursorPage<>(views.rides(items),
				Cursors.encode(last.getDepartureAt().toString(), last.getId().toString()));
	}

	public DriverRide get(UUID driverId, UUID rideId) {
		return views.ride(rides.find(rideId).filter(ride -> ride.getDriverId().equals(driverId)).orElseThrow(
				() -> new ApiException(ErrorCode.NOT_FOUND)));
	}

	/** Only before the ride starts, otherwise {@code INVALID_STATE}. */
	public DriverRide cancel(UUID driverId, UUID rideId, String reason) {
		return tx.execute(status -> {
			RidesRecord ride = rides.lock(rideId)
				.filter(row -> row.getDriverId().equals(driverId))
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (!RideStatus.NOT_STARTED.contains(RideStatus.valueOf(ride.getStatus()))) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.ride.notCancellable");
			}
			history.cancel(ride, reason.strip(), "DRIVER_CANCELLED", driverId, clock.instant());
			return views.ride(rides.find(rideId).orElseThrow());
		});
	}

	/** Microseconds, as stored, so the answer equals what is read later. */
	private static Instant stored(Instant instant) {
		return instant.truncatedTo(ChronoUnit.MICROS);
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

}
