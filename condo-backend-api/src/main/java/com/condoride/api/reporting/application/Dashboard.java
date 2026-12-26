package com.condoride.api.reporting.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BookingFigures;
import com.condoride.api.booking.application.BookingFigures.Booked;
import com.condoride.api.geo.application.PeakHours;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Window;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.reporting.application.ReportViews.Hour;
import com.condoride.api.reporting.application.ReportViews.Hours;
import com.condoride.api.reporting.application.ReportViews.Moment;
import com.condoride.api.reporting.application.ReportViews.Overview;
import com.condoride.api.reporting.application.TripFacts.Running;
import com.condoride.api.ride.application.RideFigures;
import com.condoride.api.ride.application.RideFigures.Trip;

import org.springframework.stereotype.Service;

/** How the day goes (product requirements §22.1), for the first page of the console. */
@Service
public class Dashboard {

	private static final int WEEK = 7;

	/** Trips are published for 14 days; a month back is enough to compare. */
	private static final int DAYS_BACK = 30;

	private static final int DAYS_AHEAD = 14;

	private static final int FIRST_HOUR = 5;

	private static final int LAST_HOUR = 21;

	private final RideFigures rides;

	private final BookingFigures bookings;

	private final RouteCatalog routes;

	private final PeakHours peakHours;

	private final Clock clock;

	Dashboard(RideFigures rides, BookingFigures bookings, RouteCatalog routes, PeakHours peakHours, Clock clock) {
		this.rides = rides;
		this.bookings = bookings;
		this.routes = routes;
		this.peakHours = peakHours;
		this.clock = clock;
	}

	public Overview overview() {
		Instant now = clock.instant();
		LocalDate today = TripFacts.day(now);
		LocalDate lastWeek = today.minusDays(WEEK);
		return new Overview(now, today, lastWeek, at(today, now), at(lastWeek, now.minus(WEEK, ChronoUnit.DAYS)));
	}

	/** The trips of the day as they stood at that moment. How full they were is taken from how they ended up. */
	private Moment at(LocalDate day, Instant moment) {
		List<Trip> trips = trips(day);
		List<Trip> held = trips.stream()
			.filter(trip -> !trip.calledOff() || (trip.endedAt() != null && trip.endedAt().isAfter(moment)))
			.toList();
		Running running = Running.of(
				held.stream().filter(trip -> !trip.calledOff() && !trip.departureAt().isAfter(moment)).toList(), moment);
		Booked booked = bookings.bookedAt(trips.stream().map(Trip::id).toList(), moment);
		return new Moment(
				(int) held.stream()
					.filter(trip -> trip.startedAt() != null && !trip.startedAt().isAfter(moment)
							&& (trip.endedAt() == null || trip.endedAt().isAfter(moment)))
					.count(),
				booked.seats(), Money.etb(booked.faresMinor()), running.fillPercent(), running.onTimePercent());
	}

	/** @param date in Addis Ababa; {@code null} for today */
	public Hours hours(LocalDate date) {
		LocalDate today = TripFacts.day(clock.instant());
		LocalDate day = date == null ? today : date;
		if (day.isBefore(today.minusDays(DAYS_BACK)) || day.isAfter(today.plusDays(DAYS_AHEAD))) {
			throw FieldErrors.of("date",
					"must be at most " + DAYS_BACK + " days ago and " + DAYS_AHEAD + " days ahead");
		}
		Map<Integer, List<Trip>> byHour = trips(day).stream()
			.filter(trip -> !trip.calledOff())
			.collect(Collectors.groupingBy(trip -> TripFacts.time(trip.departureAt()).getHour()));
		Collection<List<Window>> peaks = peakHours
			.of(routes.active().stream().map(version -> version.route().id()).toList())
			.values();
		return new Hours(day,
				Stream
					.concat(IntStream.rangeClosed(FIRST_HOUR, LAST_HOUR).boxed(), byHour.keySet().stream())
					.distinct()
					.sorted()
					.map(hour -> hour(hour, byHour.getOrDefault(hour, List.of()), isPeak(day, hour, peaks)))
					.toList());
	}

	private static Hour hour(int hour, List<Trip> trips, boolean peak) {
		int offered = trips.stream().mapToInt(Trip::seatsOffered).sum();
		int taken = trips.stream().mapToInt(Trip::seatsTaken).sum();
		return new Hour(hour, trips.size(), taken, offered - taken, peak);
	}

	private static boolean isPeak(LocalDate day, int hour, Collection<List<Window>> routes) {
		LocalTime start = LocalTime.of(hour, 0);
		LocalTime end = LocalTime.of(hour, 59);
		long busy = routes.stream()
			.filter(windows -> windows.stream()
				.anyMatch(window -> window.day() == day.getDayOfWeek() && window.start().isBefore(end)
						&& window.end().isAfter(start)))
			.count();
		return busy > 0 && 2 * busy >= routes.size();
	}

	private List<Trip> trips(LocalDate day) {
		return rides.departing(TripFacts.startOf(day), TripFacts.startOf(day.plusDays(1)));
	}

}
