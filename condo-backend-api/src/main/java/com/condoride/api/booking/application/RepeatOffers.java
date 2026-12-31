package com.condoride.api.booking.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.Bookability.Trip;
import com.condoride.api.booking.application.RepeatTypes.DayState;
import com.condoride.api.booking.application.RepeatTypes.MissReason;
import com.condoride.api.booking.application.RideBookings.Journey;
import com.condoride.api.booking.infrastructure.RepeatStore;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.application.PublishEligibility.Standing;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.money.Money;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.ride.application.RideSchedules;
import com.condoride.api.ride.application.RideSchedules.Occurrence;
import com.condoride.api.ride.application.RideSchedules.Schedule;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Stop;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingDaysRecord;

import org.springframework.stereotype.Component;

/**
 * What the coming rides of a schedule offer somebody who repeats a seat on it, for showing and for agreeing to a price.
 * It asks the rules of {@link Bookability} for all days together and without locks, so it reserves nothing and promises
 * nothing: a day is only booked by {@link Bookings#createRepeated}, which asks them again.
 */
@Component
class RepeatOffers {

	private final RideSchedules schedules;

	private final Rides rides;

	private final RouteCatalog routes;

	private final PublishEligibility eligibility;

	private final Fares fares;

	private final CashEligibility cash;

	private final RideBookings bookings;

	private final RepeatStore repeats;

	RepeatOffers(RideSchedules schedules, Rides rides, RouteCatalog routes, PublishEligibility eligibility, Fares fares,
			CashEligibility cash, RideBookings bookings, RepeatStore repeats) {
		this.schedules = schedules;
		this.rides = rides;
		this.routes = routes;
		this.eligibility = eligibility;
		this.fares = fares;
		this.cash = cash;
		this.bookings = bookings;
		this.repeats = repeats;
	}

	/**
	 * @param departureTime rides at another time are not what is wanted
	 * @param marks days without a booking that are known already: only the skipped ones count, the others are asked again
	 */
	record Wish(UUID passengerId, Schedule schedule, LocalTime departureTime, UUID pickupPlaceId, UUID dropoffPlaceId,
			int seats, Map<LocalDate, RecurringSeatBookingDaysRecord> marks) {
	}

	/**
	 * @param booking the passenger's active booking on the ride, however it was made; only with BOOKED
	 * @param price for all seats now; {@code null} when the ride does not serve the stops at the wanted time
	 */
	record Offer(Ride ride, LocalDate day, DayState state, MissReason reason, BookingsRecord booking, Money price) {

		/** Whether the price matters to somebody who chooses this day: it can still be booked. */
		boolean open() {
			return price != null && (state == DayState.OPEN || state == DayState.MISSED);
		}

	}

	/** Every ride of the schedule that has not left, soonest first. */
	List<Offer> of(Wish wish, Instant now) {
		List<Occurrence> occurrences = schedules.leavingAfter(wish.schedule().id(), now);
		if (occurrences.isEmpty()) {
			return List.of();
		}
		List<UUID> ids = occurrences.stream().map(Occurrence::rideId).toList();
		Map<UUID, Ride> byId = rides.findAll(ids);
		Map<UUID, BookingsRecord> booked = repeats.active(wish.passengerId(), ids);
		Map<UUID, RouteVersion> versions = routes
			.findAll(byId.values().stream().map(Ride::routeVersionId).collect(Collectors.toSet()));

		// The rides that go there at that time, whether or not a seat can be had.
		List<Trip> trips = occurrences.stream()
			.map(occurrence -> byId.get(occurrence.rideId()))
			.filter(ride -> Bookability.leavesAt(ride, wish.departureTime()))
			.flatMap(ride -> trip(ride, versions.get(ride.routeVersionId()), wish).stream())
			.toList();
		Map<UUID, Trip> tripOf = trips.stream().collect(Collectors.toMap(trip -> trip.ride().id(), trip -> trip));
		Map<UUID, Money> prices = prices(trips, wish.seats());
		Map<PublishEligibility.Trip, Standing> standings = eligibility
			.checkAll(trips.stream().map(RepeatOffers::standing).toList());
		boolean noCash = cash.restricted(Set.of(wish.schedule().driverId())).contains(wish.schedule().driverId());
		List<Journey> journeys = journeys(wish.passengerId(), trips);

		List<Offer> offers = new ArrayList<>();
		for (Occurrence occurrence : occurrences) {
			Ride ride = byId.get(occurrence.rideId());
			Trip trip = tripOf.get(ride.id());
			Money price = prices.get(ride.id());
			BookingsRecord booking = booked.get(ride.id());
			RecurringSeatBookingDaysRecord mark = wish.marks().get(occurrence.day());
			DayState state = DayState.OPEN;
			MissReason reason = null;
			if (booking != null) {
				state = DayState.BOOKED;
			}
			else if (mark != null && DayState.SKIPPED.name().equals(mark.getStatus())) {
				state = DayState.SKIPPED;
			}
			else {
				boolean available = trip != null && price != null && RideStatus.NOT_STARTED.contains(ride.status())
						&& now.isBefore(ride.bookingCutoffAt())
						&& Bookability.valid(trip.route(), standings.get(standing(trip)).eligibility());
				reason = missed(ride, trip, wish, available, noCash, journeys);
				if (!available) {
					price = null;
				}
				state = reason == null ? DayState.OPEN : DayState.MISSED;
			}
			offers.add(new Offer(ride, occurrence.day(), state, reason, booking, price));
		}
		return offers;
	}

	/** In the order in which a booking is refused. */
	private static MissReason missed(Ride ride, Trip trip, Wish wish, boolean available, boolean noCash,
			List<Journey> journeys) {
		if (!available) {
			return RideStatus.NOT_STARTED.contains(ride.status()) && !Bookability.leavesAt(ride, wish.departureTime())
					? MissReason.OTHER_TIME : MissReason.NOT_AVAILABLE;
		}
		if (journeys.stream().anyMatch(journey -> journey.overlaps(trip.pickupAt(), trip.dropoffAt()))) {
			return MissReason.OVERLAPPING_BOOKING;
		}
		if (!ride.cashAllowed() || noCash) {
			return MissReason.CASH_NOT_AVAILABLE;
		}
		return Bookability.seatsFree(ride, trip.pickup().seq(), trip.dropoff().seq(), wish.seats()) ? null
				: MissReason.FULL;
	}

	/** Without any doubt about whether it can be booked: its price only. {@code FARE_NOT_AVAILABLE} without one. */
	Money price(Ride ride, UUID pickupPlaceId, UUID dropoffPlaceId, int seats) {
		RouteVersion version = routes.find(ride.routeVersionId()).orElseThrow();
		Trip trip = trip(ride, version, pickupPlaceId, dropoffPlaceId).orElseThrow();
		return fares.price(trip.section(), seats).payable();
	}

	static boolean serves(Ride ride, UUID pickupPlaceId, UUID dropoffPlaceId) {
		Stop pickup = stop(ride, pickupPlaceId);
		Stop dropoff = stop(ride, dropoffPlaceId);
		return pickup != null && dropoff != null && Bookability.serves(pickup, dropoff);
	}

	private static Optional<Trip> trip(Ride ride, RouteVersion version, Wish wish) {
		return trip(ride, version, wish.pickupPlaceId(), wish.dropoffPlaceId());
	}

	private static Optional<Trip> trip(Ride ride, RouteVersion version, UUID pickupPlaceId, UUID dropoffPlaceId) {
		return serves(ride, pickupPlaceId, dropoffPlaceId) ? Optional
			.of(new Trip(ride, version.route(), stop(ride, pickupPlaceId), stop(ride, dropoffPlaceId), null, Duration.ZERO))
				: Optional.empty();
	}

	private static Stop stop(Ride ride, UUID placeId) {
		return ride.stops().stream().filter(stop -> stop.placeId().equals(placeId)).findFirst().orElse(null);
	}

	private Map<UUID, Money> prices(List<Trip> trips, int seats) {
		List<Optional<Price>> prices = trips.isEmpty() ? List.of()
				: fares.priceAvailable(trips.stream().map(Trip::section).toList(), seats);
		Map<UUID, Money> byRide = new HashMap<>();
		for (int i = 0; i < trips.size(); i++) {
			UUID rideId = trips.get(i).ride().id();
			prices.get(i).ifPresent(price -> byRide.put(rideId, price.payable()));
		}
		return byRide;
	}

	private List<Journey> journeys(UUID passengerId, Collection<Trip> trips) {
		if (trips.isEmpty()) {
			return List.of();
		}
		Instant from = trips.stream().map(Trip::pickupAt).min(Instant::compareTo).orElseThrow();
		Instant to = trips.stream().map(Trip::dropoffAt).max(Instant::compareTo).orElseThrow();
		return bookings.journeys(Set.of(passengerId), from, to).getOrDefault(passengerId, List.of());
	}

	private static PublishEligibility.Trip standing(Trip trip) {
		Ride ride = trip.ride();
		return new PublishEligibility.Trip(ride.driverId(), ride.vehicleId(), Bookability.departureDay(ride));
	}

}
