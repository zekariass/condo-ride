package com.condoride.api.reporting.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.BookingFigures;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.ride.application.RideFigures;
import com.condoride.api.ride.application.RideFigures.Trip;
import com.condoride.api.settlement.application.EarningsFigures;
import com.condoride.api.settlement.application.EarningsFigures.Earned;

import org.springframework.stereotype.Component;

/**
 * Puts together what the modules know of each trip. A few hundred trips a day, read when somebody asks: there is no
 * table of its own that could disagree with them.
 */
@Component
class TripFacts {

	private static final Earned NOTHING = new Earned(0, 0, 0, 0);

	private final RideFigures rides;

	private final RouteCatalog routes;

	private final BookingFigures bookings;

	private final EarningsFigures earnings;

	TripFacts(RideFigures rides, RouteCatalog routes, BookingFigures bookings, EarningsFigures earnings) {
		this.rides = rides;
		this.routes = routes;
		this.bookings = bookings;
		this.earnings = earnings;
	}

	/** Trips with a planned departure in the time, with their routes only. */
	List<RoutedTrip> routed(Instant from, Instant until) {
		List<Trip> trips = rides.departing(from, until);
		Map<UUID, RouteVersion> versions = routes
			.findAll(trips.stream().map(Trip::routeVersionId).collect(Collectors.toSet()));
		return trips.stream().map(trip -> new RoutedTrip(trip, versions.get(trip.routeVersionId()).route())).toList();
	}

	List<Fact> of(List<RoutedTrip> trips) {
		List<UUID> ids = trips.stream().map(trip -> trip.trip().id()).toList();
		Map<UUID, BookingFigures.Figures> booked = bookings.of(ids);
		Map<UUID, Earned> earned = earnings.of(ids);
		return trips.stream()
			.map(trip -> new Fact(trip.trip(), trip.route(),
					booked.getOrDefault(trip.trip().id(), BookingFigures.Figures.NONE),
					earned.getOrDefault(trip.trip().id(), NOTHING)))
			.toList();
	}

	static Instant startOf(LocalDate day) {
		return day.atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant();
	}

	static LocalDate day(Instant at) {
		return LocalDate.ofInstant(at, TimeConfig.ADDIS_ABABA);
	}

	static LocalTime time(Instant at) {
		return LocalTime.ofInstant(at, TimeConfig.ADDIS_ABABA);
	}

	/** Rounded; {@code null} of nothing. */
	static Integer percent(long part, long of) {
		return of == 0 ? null : (int) Math.round(100.0 * part / of);
	}

	record RoutedTrip(Trip trip, Route route) {
	}

	record Fact(Trip trip, Route route, BookingFigures.Figures booked, Earned earned) {
	}

	/** How full and how punctual these trips were. */
	record Running(Integer fillPercent, Integer onTimePercent) {

		static Running of(List<Trip> trips, Instant now) {
			List<Boolean> left = trips.stream().map(trip -> trip.onTime(now)).filter(Objects::nonNull).toList();
			return new Running(
					percent(trips.stream().mapToLong(Trip::seatMetersTaken).sum(),
							trips.stream().mapToLong(Trip::seatMetersOffered).sum()),
					percent(left.stream().filter(Boolean::booleanValue).count(), left.size()));
		}

	}

}
