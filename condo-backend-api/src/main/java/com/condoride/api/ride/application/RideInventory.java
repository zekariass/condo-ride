package com.condoride.api.ride.application;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.payment.application.CashPayment;
import com.condoride.api.payment.application.OnlinePayment;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.infrastructure.JoinPauseStore;
import com.condoride.api.ride.infrastructure.RideStore;
import com.condoride.jooq.ride.tables.records.RideSegmentsRecord;
import com.condoride.jooq.ride.tables.records.RideServiceLocationsRecord;
import com.condoride.jooq.ride.tables.records.RideStopsRecord;
import com.condoride.jooq.ride.tables.records.RidesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class RideInventory implements Rides {

	private final RideStore store;

	private final JoinPauseStore pauses;

	private final OnlinePayment onlinePayment;

	private final CashPayment cashPayment;

	RideInventory(RideStore store, JoinPauseStore pauses, OnlinePayment onlinePayment, CashPayment cashPayment) {
		this.cashPayment = cashPayment;
		this.store = store;
		this.pauses = pauses;
		this.onlinePayment = onlinePayment;
	}

	@Override
	public Optional<Ride> find(UUID rideId) {
		return store.find(rideId).map(this::view);
	}

	@Override
	public Map<UUID, Ride> findAll(Collection<UUID> rideIds) {
		return views(store.findAll(rideIds));
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public Optional<Ride> lock(UUID rideId) {
		return store.lock(rideId).map(this::view);
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public List<Integer> reserve(UUID rideId, int fromStopSeq, int toStopSeq, int seats) {
		List<RideSegmentsRecord> segments = lockSegments(rideId, fromStopSeq, toStopSeq, seats);
		if (segments.stream().anyMatch(segment -> segment.getSeatsReserved() + seats > segment.getCapacitySeats())) {
			throw new ApiException(ErrorCode.SEATS_UNAVAILABLE);
		}
		store.addReserved(rideId, fromStopSeq, toStopSeq - 1, seats);
		return segments.stream().map(segment -> segment.getSeq().intValue()).toList();
	}

	@Override
	@Transactional(propagation = Propagation.MANDATORY)
	public void release(UUID rideId, int fromStopSeq, int toStopSeq, int seats) {
		List<RideSegmentsRecord> segments = lockSegments(rideId, fromStopSeq, toStopSeq, seats);
		if (segments.stream().anyMatch(segment -> segment.getSeatsReserved() < seats)) {
			throw new IllegalStateException("more seats released than reserved on ride " + rideId);
		}
		store.addReserved(rideId, fromStopSeq, toStopSeq - 1, -seats);
	}

	private List<RideSegmentsRecord> lockSegments(UUID rideId, int fromStopSeq, int toStopSeq, int seats) {
		if (seats < 1 || seats > Short.MAX_VALUE || fromStopSeq < 0 || toStopSeq <= fromStopSeq
				|| toStopSeq > Short.MAX_VALUE) {
			throw new IllegalArgumentException("invalid section " + fromStopSeq + "-" + toStopSeq + " or seats " + seats);
		}
		List<RideSegmentsRecord> segments = store.lockSegments(rideId, fromStopSeq, toStopSeq - 1);
		if (segments.size() != toStopSeq - fromStopSeq) {
			throw new IllegalArgumentException("ride " + rideId + " has no section " + fromStopSeq + "-" + toStopSeq);
		}
		return segments;
	}

	private Ride view(RidesRecord ride) {
		return views(List.of(ride)).get(ride.getId());
	}

	private Map<UUID, Ride> views(List<RidesRecord> rides) {
		List<UUID> ids = rides.stream().map(RidesRecord::getId).toList();
		Map<UUID, List<RideServiceLocationsRecord>> locations = store.serviceLocations(ids);
		Map<UUID, List<RideStopsRecord>> stops = store.stops(ids);
		Map<UUID, List<RideSegmentsRecord>> segments = store.segments(ids);
		// Only asked for rides on their way: the switch says nothing about the others.
		Set<UUID> offline = pauses.paused(rides.stream()
			.filter(ride -> RideStatus.IN_PROGRESS.name().equals(ride.getStatus()))
			.map(RidesRecord::getDriverId)
			.collect(Collectors.toSet()));
		boolean payOnline = onlinePayment.on();
		boolean payCash = cashPayment.on();
		return rides.stream()
			.map(ride -> view(ride, payOnline, payCash, !offline.contains(ride.getDriverId()),
					locations.getOrDefault(ride.getId(), List.of()), stops.getOrDefault(ride.getId(), List.of()), segments.getOrDefault(ride.getId(), List.of())))
			.collect(Collectors.toMap(Ride::id, Function.identity()));
	}

	private static Ride view(RidesRecord ride, boolean payOnline, boolean payCash, boolean online,
			List<RideServiceLocationsRecord> serviceLocations,
			List<RideStopsRecord> rideStops, List<RideSegmentsRecord> rideSegments) {
		Map<UUID, RideServiceLocationsRecord> locations = serviceLocations.stream()
			.collect(Collectors.toMap(RideServiceLocationsRecord::getPlaceId, Function.identity()));
		List<Stop> stops = rideStops.stream().map(stop -> {
			RideServiceLocationsRecord location = locations.get(stop.getPlaceId());
			return new Stop(stop.getSeq(), stop.getPlaceId(), stop.getOffsetM(), stop.getPlannedArrivalAt(),
					stop.getPlannedDepartureAt(), location != null && location.getPickupEnabled(),
					location != null && location.getDropoffEnabled(), stop.getDepartedAt());
		}).toList();
		List<Segment> segments = rideSegments.stream()
			.map(segment -> new Segment(segment.getSeq(), segment.getCapacitySeats(), segment.getSeatsReserved()))
			.toList();
		return new Ride(ride.getId(), ride.getDriverId(), ride.getVehicleId(), ride.getVehicleCategoryCode(),
				ride.getRouteVersionId(), ride.getRouteDirectionType(), RideStatus.valueOf(ride.getStatus()),
				ride.getDepartureAt(), ride.getArrivalAt(), ride.getBookingCutoffAt(), ride.getSeatsTotal(),
				payCash && ride.getCashAllowed(), payOnline && ride.getDigitalAllowed(), online && ride.getEnRouteBookingEnabled(),
				ride.getBlockPickupEnabled(),
				DepartureCommitment.valueOf(ride.getDepartureCommitment()),
				ride.getMinPassengers() == null ? null : ride.getMinPassengers().intValue(),
				ride.getMinJourneyRevenueMinor() == null ? null
						: new Money(ride.getMinJourneyRevenueMinor(), ride.getCurrency()),
				ride.getConditionalDeadlineAt(), stops, segments, ride.getPublishedAt());
	}

}
