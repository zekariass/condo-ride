package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.Fares.Section;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Stop;

import org.springframework.stereotype.Component;

/**
 * Whether a passenger may book a section of a ride now (technical design §8.1, §9.8). A quote asks without locks; a
 * booking asks again with the passenger and the ride locked, and then the answer holds until it commits.
 *
 * <p>Driver, vehicle, documents and route are read without locking them, on purpose. Publishing locks driver, then
 * vehicle; taking them here after the ride would invite deadlocks, and taking them first would make all bookings of a
 * driver's rides wait for each other. Nothing is lost: suspending a driver cancels the rides, which takes each ride's
 * lock and therefore also ends a booking that slipped in before (see {@link RideCancellationListener}). Suspending a
 * vehicle, a document running out and pausing a route leave existing bookings alone anyway, so a booking that commits
 * at that same moment is treated like one made just before.
 */
@Component
class Bookability {

	private final PublishEligibility eligibility;

	private final RouteCatalog routes;

	private final BookingStore bookings;

	Bookability(PublishEligibility eligibility, RouteCatalog routes, BookingStore bookings) {
		this.eligibility = eligibility;
		this.routes = routes;
		this.bookings = bookings;
	}

	/** @return the section, once every condition except the passenger's own bookings and the seats is met */
	Trip check(Ride ride, UUID passengerId, UUID pickupPlaceId, UUID dropoffPlaceId, Instant now) {
		if (ride.driverId().equals(passengerId)) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE, "problem.booking.ownRide");
		}
		if (!RideStatus.NOT_STARTED.contains(ride.status())) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE);
		}
		if (!now.isBefore(ride.bookingCutoffAt())) {
			throw new ApiException(ErrorCode.BOOKING_CUTOFF_PASSED);
		}
		Stop pickup = stop(ride, pickupPlaceId);
		Stop dropoff = stop(ride, dropoffPlaceId);
		if (!pickup.pickup() || !dropoff.dropoff() || pickup.seq() >= dropoff.seq()) {
			throw new ApiException(ErrorCode.INVALID_STOPS);
		}
		Route route = routes.find(ride.routeVersionId()).orElseThrow().route();
		LocalDate day = LocalDate.ofInstant(ride.departureAt(), TimeConfig.ADDIS_ABABA);
		if (!route.active() || eligibility.check(ride.driverId(), ride.vehicleId(), day).blocker() != null) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE);
		}
		return new Trip(ride, route, pickup, dropoff);
	}

	void requireNoActiveBooking(UUID rideId, UUID passengerId) {
		if (bookings.hasActive(rideId, passengerId)) {
			throw new ApiException(ErrorCode.DUPLICATE_ACTIVE_BOOKING);
		}
	}

	/** From pickup to drop-off; getting off at the moment the next ride collects is fine. */
	void requireFreeTime(Trip trip, UUID passengerId) {
		if (bookings.hasActiveBetween(passengerId, trip.pickupAt(), trip.dropoffAt())) {
			throw new ApiException(ErrorCode.OVERLAPPING_BOOKING);
		}
	}

	/** Without a lock: {@link com.condoride.api.ride.application.Rides#reserve} decides. */
	void requireSeats(Trip trip, int seats) {
		boolean free = trip.ride()
			.segments()
			.stream()
			.filter(segment -> segment.seq() >= trip.pickup().seq() && segment.seq() < trip.dropoff().seq())
			.allMatch(segment -> segment.seatsFree() >= seats);
		if (!free) {
			throw new ApiException(ErrorCode.SEATS_UNAVAILABLE);
		}
	}

	private static Stop stop(Ride ride, UUID placeId) {
		return ride.stops()
			.stream()
			.filter(stop -> stop.placeId().equals(placeId))
			.findFirst()
			.orElseThrow(() -> new ApiException(ErrorCode.INVALID_STOPS));
	}

	/** The section of a ride that a passenger travels. */
	record Trip(Ride ride, Route route, Stop pickup, Stop dropoff) {

		Instant pickupAt() {
			return pickup.plannedDepartureAt();
		}

		Instant dropoffAt() {
			return dropoff.plannedArrivalAt();
		}

		Section section() {
			return new Section(route.id(), ride.directionType(), route.originCommunityId(), ride.vehicleCategoryCode(),
					pickup.placeId(), dropoff.placeId(), dropoff.offsetM() - pickup.offsetM(),
					(int) Duration.between(pickupAt(), dropoffAt()).toSeconds(), pickupAt());
		}

	}

}
