package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.booking.application.JoiningRules.Joining;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.application.PublishEligibility.Eligibility;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.Fares.Section;
import com.condoride.api.ride.application.RideRuns.Progress;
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
 *
 * <p>The single rules are methods of their own, because {@link JoinableRides} asks them for many rides at once.
 */
@Component
class Bookability {

	private final PublishEligibility eligibility;

	private final RouteCatalog routes;

	private final BookingStore bookings;

	private final JoiningRules joining;

	Bookability(PublishEligibility eligibility, RouteCatalog routes, BookingStore bookings, JoiningRules joining) {
		this.joining = joining;
		this.eligibility = eligibility;
		this.routes = routes;
		this.bookings = bookings;
	}

	/**
	 * @param progress of the ride if it is on its way, else {@code null}. It is read before the ride is locked, because
	 * it can ask Redis and the routing provider, and records passed stops under the same lock; what must not be
	 * outdated is compared with the locked ride here ({@link #approach}).
	 * @return the section, once every condition except the passenger's own bookings and the seats is met
	 */
	Trip check(Ride ride, UUID passengerId, UUID pickupPlaceId, UUID dropoffPlaceId, Progress progress, Instant now) {
		if (ownRide(ride, passengerId)) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE, "problem.booking.ownRide");
		}
		Joining rule = ride.status() == RideStatus.IN_PROGRESS ? joining.current() : null;
		boolean onItsWay = rule != null && joinable(ride, rule);
		if (!onItsWay && !RideStatus.NOT_STARTED.contains(ride.status())) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE);
		}
		if (!onItsWay && !now.isBefore(ride.bookingCutoffAt())) {
			throw new ApiException(ErrorCode.BOOKING_CUTOFF_PASSED);
		}
		Stop pickup = stop(ride, pickupPlaceId);
		Stop dropoff = stop(ride, dropoffPlaceId);
		if (!serves(pickup, dropoff)) {
			throw new ApiException(ErrorCode.INVALID_STOPS);
		}
		Route route = routes.find(ride.routeVersionId()).orElseThrow().route();
		if (!valid(route, eligibility.check(ride.driverId(), ride.vehicleId(), departureDay(ride)))) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE);
		}
		Approach approach = onItsWay
				? approach(ride, progress, pickup.seq(), dropoff.seq(), rule.minPickupLead(), now)
					.orElseThrow(() -> new ApiException(ErrorCode.PICKUP_NOT_REACHABLE))
				: null;
		return new Trip(ride, route, pickup, dropoff, approach, Duration.ZERO);
	}

	static boolean ownRide(Ride ride, UUID passengerId) {
		return ride.driverId().equals(passengerId);
	}

	/** On its way, and taking requests: who books it asks the driver. */
	static boolean joinable(Ride ride, Joining rule) {
		return rule.allowed() && ride.status() == RideStatus.IN_PROGRESS && ride.enRouteBookingEnabled();
	}

	static boolean serves(Stop pickup, Stop dropoff) {
		return pickup.pickup() && dropoff.dropoff() && pickup.seq() < dropoff.seq();
	}

	/** @param eligibility on the {@link #departureDay} */
	static boolean valid(Route route, Eligibility eligibility) {
		return route.active() && eligibility.blocker() == null;
	}

	/** Documents have to be in force on this day, also when the ride ends after midnight. */
	static LocalDate departureDay(Ride ride) {
		return LocalDate.ofInstant(ride.departureAt(), TimeConfig.ADDIS_ABABA);
	}

	/** At this time of day in Addis Ababa. */
	static boolean leavesAt(Ride ride, LocalTime time) {
		return LocalTime.ofInstant(ride.departureAt(), TimeConfig.ADDIS_ABABA).equals(time);
	}

	static boolean seatsFree(Ride ride, int pickupSeq, int dropoffSeq, int seats) {
		return ride.segments()
			.stream()
			.filter(segment -> segment.seq() >= pickupSeq && segment.seq() < dropoffSeq)
			.allMatch(segment -> segment.seatsFree() >= seats);
	}

	/**
	 * When the vehicle reaches this section, or empty when it cannot be joined there: the position is unknown or old,
	 * the pickup is less than {@code lead} away, or passed since {@code progress} was read.
	 */
	static Optional<Approach> approach(Ride ride, Progress progress, int pickupSeq, int dropoffSeq, Duration lead,
			Instant now) {
		if (ride.stops().stream().anyMatch(stop -> stop.seq() >= pickupSeq && stop.departedAt() != null)) {
			return Optional.empty();
		}
		return Approach.of(progress, pickupSeq, dropoffSeq)
			.filter(approach -> !approach.pickupAt().isBefore(now.plus(lead)));
	}

	/** One active booking per ride, and only one request to join it on its way, whatever became of that. */
	void requireNoOtherBooking(Ride ride, UUID passengerId) {
		if (bookings.hasActive(ride.id(), passengerId)) {
			throw new ApiException(ErrorCode.DUPLICATE_ACTIVE_BOOKING);
		}
		if (ride.status() == RideStatus.IN_PROGRESS && bookings.hasAskedToJoin(ride.id(), passengerId)) {
			throw new ApiException(ErrorCode.JOIN_REQUEST_CLOSED);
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
		if (!seatsFree(trip.ride(), trip.pickup().seq(), trip.dropoff().seq(), seats)) {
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

	/**
	 * The section of a ride that a passenger travels.
	 *
	 * @param approach only for a ride on its way
	 * @param earlier how long before the stop the passenger is collected at the block; zero at the stop
	 */
	record Trip(Ride ride, Route route, Stop pickup, Stop dropoff, Approach approach, Duration earlier) {

		Trip fromBlock(Duration detour) {
			return new Trip(ride, route, pickup, dropoff, approach, detour);
		}


		Instant pickupAt() {
			return approach == null ? pickup.plannedDepartureAt().minus(earlier) : approach.pickupAt();
		}

		Instant dropoffAt() {
			return approach == null ? dropoff.plannedArrivalAt() : approach.dropoffAt();
		}

		/** Always the planned times: a ride that is late or in traffic costs what it costs everybody else. */
		Section section() {
			Instant plannedPickup = pickup.plannedDepartureAt();
			return new Section(route.id(), ride.directionType(), route.originCommunityId(), ride.vehicleCategoryCode(),
					pickup.placeId(), dropoff.placeId(), dropoff.offsetM() - pickup.offsetM(),
					(int) Duration.between(plannedPickup, dropoff.plannedArrivalAt()).toSeconds(), plannedPickup);
		}

	}

}
