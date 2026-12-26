package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.booking.application.RideBookings.Journey;
import com.condoride.api.booking.application.RideBookings.PastTrip;
import com.condoride.api.demand.application.DemandViews.UsualRide;
import com.condoride.api.demand.application.DemandViews.UsualRideOffer;
import com.condoride.api.demand.application.SearchCommands.Semantics;
import com.condoride.api.demand.application.SearchCommands.Window;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;

import org.springframework.stereotype.Service;

/**
 * "Book again" (product requirements §10.8): the way the passenger rode lately, on the next day it fits, at about the
 * same time. Only an offer: the passenger sees the fare and books it like any other ride.
 */
@Service
public class UsualRides {

	private static final Duration LATELY = Duration.ofDays(14);

	private static final int MOST_TRIPS = 20;

	private static final int MOST_WAYS = 3;

	/** After a Friday comes a Monday. */
	private static final int DAYS_AHEAD = 3;

	private static final Duration ABOUT = Duration.ofMinutes(30);

	private static final int NOON = 12;

	private final RideBookings bookings;

	private final RideSearches searches;

	private final Rides rides;

	private final Clock clock;

	UsualRides(RideBookings bookings, RideSearches searches, Rides rides, Clock clock) {
		this.bookings = bookings;
		this.searches = searches;
		this.rides = rides;
		this.clock = clock;
	}

	/** The soonest one that can be booked; none for a time at which the passenger has a booking already. */
	public UsualRide next(UUID passengerId) {
		Instant now = clock.instant();
		List<Again> ways = ways(bookings.pastTrips(passengerId, now.minus(LATELY), MOST_TRIPS), now);
		if (ways.isEmpty()) {
			return new UsualRide(null);
		}
		List<Journey> booked = bookings
			.journeys(Set.of(passengerId), now, now.plus(Duration.ofDays(DAYS_AHEAD + 1)))
			.getOrDefault(passengerId, List.of());
		Map<UUID, Ride> past = rides.findAll(ways.stream().map(way -> way.trip().rideId()).collect(Collectors.toSet()));
		return new UsualRide(ways.stream()
			.filter(way -> booked.stream()
				.noneMatch(journey -> journey.overlaps(way.from(now), way.at().plus(way.duration()).plus(ABOUT))))
			.flatMap(way -> offer(passengerId, way, past.get(way.trip().rideId()).driverId(), now).stream())
			.findFirst()
			.orElse(null));
	}

	private Optional<UsualRideOffer> offer(UUID passengerId, Again way, UUID driverId, Instant now) {
		PastTrip trip = way.trip();
		// Not centred on the time once a part of the window has passed; then the soonest is the nearest anyway.
		Window window = new Window(way.from(now), way.at().plus(ABOUT), Semantics.AROUND);
		return searches
			.nearest(passengerId, trip.pickupPlaceId(), trip.dropoffPlaceId(), window, trip.seats(), driverId)
			.map(ride -> new UsualRideOffer(ride, trip.seats(), trip.pickupAt()));
	}

	/** Each way once for the morning and once for the rest of the day, as ridden last; the soonest first. */
	private static List<Again> ways(List<PastTrip> latestFirst, Instant now) {
		Set<List<Object>> seen = new HashSet<>();
		List<Again> ways = new ArrayList<>();
		for (PastTrip trip : latestFirst) {
			ZonedDateTime then = trip.pickupAt().atZone(TimeConfig.ADDIS_ABABA);
			if (seen.add(List.of(trip.pickupPlaceId(), trip.dropoffPlaceId(), then.getHour() < NOON))) {
				nextTime(then, now).ifPresent(at -> ways.add(new Again(trip, at)));
			}
		}
		return ways.stream().sorted(Comparator.comparing(Again::at)).limit(MOST_WAYS).toList();
	}

	/** The same time on the next day of its kind: a working day after a working day, a weekend after a weekend. */
	static Optional<Instant> nextTime(ZonedDateTime then, Instant now) {
		LocalDate today = LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA);
		return today.datesUntil(today.plusDays(DAYS_AHEAD + 1))
			.filter(day -> weekend(day.getDayOfWeek()) == weekend(then.getDayOfWeek()))
			.map(day -> day.atTime(then.toLocalTime()).atZone(TimeConfig.ADDIS_ABABA).toInstant())
			.filter(at -> at.isAfter(now))
			.findFirst();
	}

	private static boolean weekend(DayOfWeek day) {
		return day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY;
	}

	private record Again(PastTrip trip, Instant at) {

		Instant from(Instant now) {
			Instant from = at.minus(ABOUT);
			return from.isBefore(now) ? now : from;
		}

		Duration duration() {
			return Duration.between(trip.pickupAt(), trip.dropoffAt());
		}

	}

}
