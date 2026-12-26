package com.condoride.api.reporting.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.demand.application.RoutesWanted;
import com.condoride.api.demand.application.RoutesWanted.Search;
import com.condoride.api.geo.application.PeakHours;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.geo.application.RouteCatalog.Window;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.reporting.application.ReportViews.DirectionFigures;
import com.condoride.api.reporting.application.ReportViews.Figures;
import com.condoride.api.reporting.application.ReportViews.ReportDay;
import com.condoride.api.reporting.application.ReportViews.ReportTime;
import com.condoride.api.reporting.application.ReportViews.RouteFigures;
import com.condoride.api.reporting.application.ReportViews.RouteReport;
import com.condoride.api.reporting.application.TripFacts.Fact;
import com.condoride.api.reporting.application.TripFacts.RoutedTrip;
import com.condoride.api.reporting.application.TripFacts.Running;
import com.condoride.api.ride.application.RideFigures.Trip;
import com.condoride.api.ride.application.RideStatus;

import org.springframework.stereotype.Service;

/** Trips, seats, demand and money by route and direction (product requirements §23, AC-26). */
@Service
public class RouteReports {

	/** A quarter: with the time before it, twice as many days are read. */
	static final int MOST_DAYS = 92;

	private final TripFacts facts;

	private final RouteCatalog routes;

	private final PeakHours peakHours;

	private final RoutesWanted wanted;

	private final Clock clock;

	RouteReports(TripFacts facts, RouteCatalog routes, PeakHours peakHours, RoutesWanted wanted, Clock clock) {
		this.facts = facts;
		this.routes = routes;
		this.peakHours = peakHours;
		this.wanted = wanted;
		this.clock = clock;
	}

	public RouteReport report(ReportQuery query) {
		Instant now = clock.instant();
		ReportQuery.Days days = query.days(TripFacts.day(now), MOST_DAYS);
		int length = days.length();
		Instant from = TripFacts.startOf(days.from());
		Instant until = TripFacts.startOf(days.to().plusDays(1));
		Instant beforeUntil = earlier(from, now.minus(length, ChronoUnit.DAYS));

		Set<UUID> ofCommunity = query.communityId() == null ? null : routes.ofCommunity(query.communityId());
		Predicate<UUID> inCommunity = route -> ofCommunity == null || ofCommunity.contains(route);
		List<RoutedTrip> trips = facts.routed(TripFacts.startOf(days.from().minusDays(length)), until)
			.stream()
			.filter(trip -> inCommunity.test(trip.route().id()))
			.filter(trip -> query.vehicleCategory() == null
					|| query.vehicleCategory().equals(trip.trip().vehicleCategory()))
			.toList();
		List<Search> searches = from.isBefore(wanted.completeSince()) ? null
				: wanted.between(from, until).stream().filter(search -> inCommunity.test(search.routeId())).toList();

		Map<UUID, Route> named = trips.stream()
			.map(RoutedTrip::route)
			.collect(Collectors.toMap(Route::id, Function.identity(), (a, b) -> a, HashMap::new));
		if (searches != null) {
			named.putAll(routes.routes(searches.stream()
				.map(Search::routeId)
				.filter(route -> !named.containsKey(route))
				.collect(Collectors.toSet())));
		}
		if (query.time() != ReportTime.ALL) {
			Map<UUID, List<Window>> hours = peakHours.of(named.keySet());
			boolean peak = query.time() == ReportTime.PEAK;
			trips = trips.stream()
				.filter(trip -> peak == touches(hours.get(trip.route().id()), trip.trip().departureAt(),
						trip.trip().departureAt()))
				.toList();
			searches = searches == null ? null
					: searches.stream()
						.filter(search -> peak == touches(hours.get(search.routeId()), search.from(), search.to()))
						.toList();
		}

		List<Fact> all = facts.of(trips);
		List<Fact> current = all.stream().filter(fact -> !fact.trip().departureAt().isBefore(from)).toList();
		List<Fact> before = all.stream().filter(fact -> fact.trip().departureAt().isBefore(beforeUntil)).toList();
		return new RouteReport(days.from(), days.to(), days.from().minusDays(length), days.from().minusDays(1),
				figures(current, searches, now), figures(before, null, now), byDay(days, current),
				byDirection(current, searches, named, now), byRoute(current, searches, named, now));
	}

	private static List<ReportDay> byDay(ReportQuery.Days days, List<Fact> facts) {
		Map<LocalDate, List<Fact>> byDay = facts.stream()
			.filter(fact -> !fact.trip().calledOff())
			.collect(Collectors.groupingBy(fact -> TripFacts.day(fact.trip().departureAt())));
		return days.each()
			.map(day -> new ReportDay(day, byDay.getOrDefault(day, List.of()).size(),
					sum(byDay.getOrDefault(day, List.of()), fact -> fact.booked().passengers())))
			.toList();
	}

	private static List<DirectionFigures> byDirection(List<Fact> facts, List<Search> searches, Map<UUID, Route> routes,
			Instant now) {
		return Stream.of("OUTBOUND", "RETURN", "OTHER")
			.filter(direction -> !"OTHER".equals(direction)
					|| facts.stream().anyMatch(fact -> direction.equals(fact.route().directionType())))
			.map(direction -> new DirectionFigures(direction,
					figures(facts.stream().filter(fact -> direction.equals(fact.route().directionType())).toList(),
							of(searches, search -> direction.equals(routes.get(search.routeId()).directionType())), now)))
			.toList();
	}

	private static List<RouteFigures> byRoute(List<Fact> facts, List<Search> searches, Map<UUID, Route> routes,
			Instant now) {
		Map<UUID, List<Fact>> trips = facts.stream().collect(Collectors.groupingBy(fact -> fact.route().id()));
		Map<UUID, List<Search>> looked = searches == null ? Map.of()
				: searches.stream().collect(Collectors.groupingBy(Search::routeId));
		return Stream.concat(trips.keySet().stream(), looked.keySet().stream())
			.distinct()
			.map(routes::get)
			.sorted(Comparator.comparing(Route::code))
			.map(route -> new RouteFigures(route.id(), route.code(), route.nameEn(), route.nameAm(), route.directionType(),
					figures(trips.getOrDefault(route.id(), List.of()),
							searches == null ? null : looked.getOrDefault(route.id(), List.of()), now)))
			.toList();
	}

	private static List<Search> of(List<Search> searches, Predicate<Search> which) {
		return searches == null ? null : searches.stream().filter(which).toList();
	}

	/** @param searches {@code null} when they are not known */
	private static Figures figures(List<Fact> facts, List<Search> searches, Instant now) {
		List<Fact> held = facts.stream().filter(fact -> !fact.trip().calledOff()).toList();
		List<Trip> trips = held.stream().map(Fact::trip).toList();
		Running running = Running.of(trips, now);
		int passengers = sum(held, fact -> fact.booked().passengers());
		long fares = total(held, fact -> fact.booked().faresMinor());
		return new Figures(trips.size(),
				(int) trips.stream().filter(trip -> trip.status() == RideStatus.COMPLETED).count(),
				facts.size() - held.size(), passengers, sum(held, fact -> fact.booked().joinedOnTheWay()),
				sum(held, fact -> fact.booked().noShows()), sum(facts, fact -> fact.booked().cancelled()),
				sum(held, fact -> fact.trip().seatsOffered()),
				sum(held, fact -> fact.trip().seatsOffered() - fact.trip().seatsTaken()), running.fillPercent(),
				running.onTimePercent(), Money.etb(fares),
				passengers == 0 ? null : Money.etb(Math.round((double) fares / passengers)),
				Money.etb(total(held, fact -> fact.earned().commissionMinor())),
				Money.etb(total(held, fact -> fact.earned().netMinor())),
				searches == null ? null : (int) searches.stream().map(Search::personId).distinct().count(),
				searches == null ? null : foundNone(searches));
	}

	/** People for whom there was a day on which none of their searches found anything. */
	private static int foundNone(List<Search> searches) {
		Map<PersonDay, Boolean> found = new HashMap<>();
		searches.forEach(search -> found.merge(new PersonDay(search.personId(), TripFacts.day(search.from())),
				search.found(), Boolean::logicalOr));
		Set<UUID> people = new HashSet<>();
		found.forEach((personDay, any) -> {
			if (!any) {
				people.add(personDay.personId());
			}
		});
		return people.size();
	}

	/** Whether the time from … to touches a peak window of its days; a moment also at the end of one. */
	static boolean touches(List<Window> windows, Instant from, Instant to) {
		return TripFacts.day(from).datesUntil(TripFacts.day(to).plusDays(1)).anyMatch(day -> windows.stream()
			.filter(window -> window.day() == day.getDayOfWeek())
			.anyMatch(window -> !TripFacts.startOf(day).plusSeconds(window.start().toSecondOfDay()).isAfter(to)
					&& !TripFacts.startOf(day).plusSeconds(window.end().toSecondOfDay()).isBefore(from)));
	}

	private static Instant earlier(Instant a, Instant b) {
		return a.isBefore(b) ? a : b;
	}

	private static int sum(Collection<Fact> facts, ToIntFunction<Fact> of) {
		return facts.stream().mapToInt(of).sum();
	}

	private static long total(Collection<Fact> facts, ToLongFunction<Fact> of) {
		return facts.stream().mapToLong(of).sum();
	}

	private record PersonDay(UUID personId, LocalDate day) {
	}

	/** @param from and {@code to} may be {@code null}: from the first of this month until today */
	public record ReportQuery(LocalDate from, LocalDate to, UUID communityId, String vehicleCategory, ReportTime time) {

		Days days(LocalDate today, int most) {
			LocalDate last = to == null ? today : to;
			LocalDate first = from == null ? last.withDayOfMonth(1) : from;
			return Days.checked(first, last, today, most);
		}

		/** Both included. */
		record Days(LocalDate from, LocalDate to) {

			static Days checked(LocalDate from, LocalDate to, LocalDate today, int most) {
				FieldErrors errors = new FieldErrors();
				if (to.isAfter(today)) {
					errors.add("to", "must not be in the future");
				}
				if (from.isAfter(to)) {
					errors.add("from", "must not be after the last day");
				}
				else if (from.until(to, ChronoUnit.DAYS) >= most) {
					errors.add("from", "must be at most " + most + " days with the last one");
				}
				errors.throwIfAny();
				return new Days(from, to);
			}

			int length() {
				return (int) from.until(to, ChronoUnit.DAYS) + 1;
			}

			Stream<LocalDate> each() {
				return from.datesUntil(to.plusDays(1));
			}

		}

	}

}
