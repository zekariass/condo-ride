package com.condoride.api.ride.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.RouteCatalog.Stop;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.JourneyFares.Fare;
import com.condoride.api.ride.application.PublishRules.Policy;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.jooq.ride.tables.records.RideSegmentsRecord;
import com.condoride.jooq.ride.tables.records.RideServiceLocationsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Turns a checked journey into a PUBLISHED ride with its stops and seat inventory. */
@Component
class RidePublisher {

	private final RideStore rides;

	private final JourneyFares fares;

	private final RideHistory history;

	private final RideProperties properties;

	private final Clock clock;

	RidePublisher(RideStore rides, JourneyFares fares, RideHistory history, RideProperties properties, Clock clock) {
		this.rides = rides;
		this.fares = fares;
		this.history = history;
		this.properties = properties;
		this.clock = clock;
	}

	/**
	 * Driver and vehicle must be locked in this transaction
	 * ({@link com.condoride.api.driver.application.PublishEligibility#lockAndCheck}): that is what keeps two rides
	 * published at the same moment from overlapping.
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	UUID publish(UUID driverId, JourneyPlan plan, Offer offer) {
		requireFree(driverId, plan);
		Fare fare = fares.of(plan);
		Instant now = clock.instant();
		RidesRecord ride = new RidesRecord().setId(Ids.newId())
			.setDriverId(driverId)
			.setVehicleId(plan.vehicle().id())
			.setVehicleCategoryCode(plan.vehicle().categoryCode())
			.setRouteVersionId(plan.route().id())
			.setRouteDirectionType(plan.route().route().directionType())
			.setScheduleId(offer.scheduleId())
			.setOccurrenceDate(offer.occurrenceDate())
			.setStatus(RideStatus.PUBLISHED.name())
			.setDepartureAt(plan.departureAt())
			.setArrivalAt(plan.arrivalAt())
			.setBookingCutoffAt(plan.departureAt().minus(Duration.ofMinutes(offer.bookingCutoffMinutes())))
			.setSeatsTotal((short) plan.seats())
			.setFullRouteFareMinor(fare.perSeatFullRoute().amountMinor())
			.setCurrency(fare.perSeatFullRoute().currency())
			.setFareTableId(fare.fareTableId())
			.setCashAllowed(offer.cashAllowed())
			.setDigitalAllowed(offer.digitalAllowed())
			.setDepartureCommitment(offer.policy().commitment().name())
			.setMinPassengers(
					offer.policy().minimumPassengers() == null ? null : offer.policy().minimumPassengers().shortValue())
			.setMinJourneyRevenueMinor(offer.policy().minimumRevenueMinor())
			.setConditionalDeadlineAt(offer.policy().deadlineAt())
			.setEnRouteBookingEnabled(offer.enRouteBookingEnabled())
			.setBlockPickupEnabled(offer.blockPickupEnabled())
			.setPublishedAt(now)
			.setCreatedAt(now)
			.setVersion(0);
		rides.insert(ride, serviceLocations(ride.getId(), plan), stops(ride.getId(), plan),
				segments(ride.getId(), plan));
		history.published(ride, now);
		return ride.getId();
	}

	/** Every ride takes from its departure to its planned arrival plus the buffer. */
	private void requireFree(UUID driverId, JourneyPlan plan) {
		Instant from = plan.departureAt().minus(properties.turnaroundBuffer());
		Instant to = plan.arrivalAt().plus(properties.turnaroundBuffer());
		rides.findOverlapping(driverId, plan.vehicle().id(), from, to).ifPresent(other -> {
			throw new ApiException(ErrorCode.JOURNEY_CONFLICT, other.getDriverId().equals(driverId)
					? "problem.ride.conflict.driver" : "problem.ride.conflict.vehicle");
		});
	}

	private static List<RideServiceLocationsRecord> serviceLocations(UUID rideId, JourneyPlan plan) {
		return plan.locations()
			.stream()
			.map(location -> new RideServiceLocationsRecord().setRideId(rideId)
				.setPlaceId(location.stop().placeId())
				.setPickupEnabled(location.pickup())
				.setDropoffEnabled(location.dropoff())
				.setIsInitialCollection(location.initialCollection())
				.setSource(plan.routeDefault() ? "ROUTE_DEFAULT" : "DRIVER"))
			.toList();
	}

	private static List<RideStopsRecord> stops(UUID rideId, JourneyPlan plan) {
		return plan.route()
			.stops()
			.stream()
			.map(stop -> new RideStopsRecord().setRideId(rideId)
				.setSeq((short) stop.seq())
				.setPlaceId(stop.placeId())
				.setOffsetM(stop.offsetM())
				.setPlannedArrivalAt(plan.timeAt(stop))
				.setPlannedDepartureAt(plan.timeAt(stop))
				.setPickupAllowed(stop.pickupAllowed())
				.setDropoffAllowed(stop.dropoffAllowed()))
			.toList();
	}

	/** One per pair of consecutive stops, all with the full capacity. */
	private static List<RideSegmentsRecord> segments(UUID rideId, JourneyPlan plan) {
		List<Stop> stops = plan.route().stops();
		List<RideSegmentsRecord> segments = new ArrayList<>();
		for (int i = 0; i < stops.size() - 1; i++) {
			Stop start = stops.get(i);
			Stop end = stops.get(i + 1);
			segments.add(new RideSegmentsRecord().setRideId(rideId)
				.setSeq((short) start.seq())
				.setStartSeq((short) start.seq())
				.setEndSeq((short) end.seq())
				.setStartPlaceId(start.placeId())
				.setEndPlaceId(end.placeId())
				.setStartOffsetM(start.offsetM())
				.setEndOffsetM(end.offsetM())
				.setCapacitySeats((short) plan.seats())
				.setSeatsReserved((short) 0)
				.setVersion(0));
		}
		return segments;
	}

	/** How a journey is offered. {@code scheduleId} and {@code occurrenceDate} are {@code null} for a single ride. */
	record Offer(boolean cashAllowed, boolean digitalAllowed, boolean enRouteBookingEnabled,
			boolean blockPickupEnabled, int bookingCutoffMinutes,
			Policy policy, UUID scheduleId, LocalDate occurrenceDate) {
	}

}
