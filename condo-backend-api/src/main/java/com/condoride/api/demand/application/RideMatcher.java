package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.condoride.api.booking.application.JoinableRides;
import com.condoride.api.booking.application.JoinableRides.Answer;
import com.condoride.api.booking.application.JoinableRides.Joining;
import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.application.SearchCommands.Semantics;
import com.condoride.api.demand.application.SearchCommands.Tab;
import com.condoride.api.demand.application.SearchCommands.Window;
import com.condoride.api.demand.application.WalkableStops.Ends;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideSearch;
import com.condoride.api.ride.application.RideSearch.OnTheWayQuery;
import com.condoride.api.ride.application.RideSearch.Query;
import com.condoride.api.ride.application.RideSearch.Section;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;

import org.springframework.stereotype.Component;

/**
 * The search engine (technical design §9.3, §9.4): which rides can be booked now by somebody who wants to travel like
 * this. Browse, Smart search and route alerts all ask here, so they can never disagree. Reads only, and with the same
 * few queries however many rides there are.
 */
@Component
class RideMatcher {

	private final RideSearch rides;

	private final RideBookings bookings;

	private final JoinableRides joinableRides;

	private final OfferedSections sections;

	private final DemandProperties properties;

	private final Clock clock;

	RideMatcher(RideSearch rides, RideBookings bookings, JoinableRides joinableRides, OfferedSections sections,
			DemandProperties properties, Clock clock) {
		this.rides = rides;
		this.bookings = bookings;
		this.joinableRides = joinableRides;
		this.sections = sections;
		this.properties = properties;
		this.clock = clock;
	}

	/** Every ride that fits, on its best section, by ride id. */
	Map<UUID, Match> matches(UUID passengerId, Ask ask) {
		List<Offered> offered = offered(passengerId, List.of(ask)).getFirst();
		return offered.isEmpty() ? Map.of() : Match.best(offered, ask.ends(), bookings
			.confirmed(offered.stream().map(Offered::rideId).collect(Collectors.toSet())));
	}

	/** How many rides fit each of these, in their order: two queries for each, and the others once for all. */
	List<Integer> counts(UUID passengerId, List<Ask> asks) {
		return asks.isEmpty() ? List.of()
				: offered(passengerId, asks).stream()
					.map(offered -> (int) offered.stream().map(Offered::rideId).distinct().count())
					.toList();
	}

	/** What each of these finds for nobody in particular, in their order: two queries for each, the others once for all. */
	List<List<Offered>> offers(List<Ask> asks) {
		return asks.isEmpty() ? List.of() : offered(null, asks);
	}

	/**
	 * Everything these rides offer until {@code until}, to nobody in particular: whether it is somebody's own ride, or
	 * one they booked, is for the caller to check.
	 */
	List<Offered> offeredBy(Collection<UUID> rideIds, Instant until) {
		Instant now = clock.instant();
		return rideIds.isEmpty() || !until.isAfter(now) ? List.of()
				: offered(null, List.of(new Ask(new Ends(null, null), new Window(now, until, Semantics.LEAVE_AFTER), 1,
						null, false, null, null, null, rideIds, Integer.MAX_VALUE)))
					.getFirst();
	}

	/** For each ask, in its order, the sections that fit. Totals are for the fewest seats that any of them asks for. */
	private List<List<Offered>> offered(UUID passengerId, List<Ask> asks) {
		int seats = asks.stream().mapToInt(Ask::seats).min().orElseThrow();
		List<List<Section>> scheduled = asks.stream().map(ask -> scheduled(passengerId, ask)).toList();
		// After the others: a ride that starts in between is then found here, not lost.
		List<List<Section>> underWay = asks.stream().map(ask -> underWay(passengerId, ask)).toList();
		Map<JoinableRides.Section, Answer> answers = joinableRides.ask(passengerId,
				underWay.stream().flatMap(List::stream).map(OfferedSections::asked).distinct().toList(), seats);
		List<Map<Section, Joining>> candidates = IntStream.range(0, asks.size())
			.mapToObj(i -> candidates(scheduled.get(i), underWay.get(i), answers, asks.get(i).window()))
			.toList();
		Set<Section> all = new LinkedHashSet<>();
		candidates.forEach(sections -> all.addAll(sections.keySet()));
		Map<Section, Offered> valid = sections.valid(List.copyOf(all), seats)
			.stream()
			.collect(Collectors.toMap(Offered::section, Function.identity()));
		return IntStream.range(0, asks.size())
			.mapToObj(i -> candidates.get(i)
				.entrySet()
				.stream()
				.filter(section -> valid.containsKey(section.getKey()))
				.map(section -> valid.get(section.getKey()).joinedAs(section.getValue()))
				.filter(asks.get(i)::affords)
				.toList())
			.toList();
	}

	private List<Section> scheduled(UUID passengerId, Ask ask) {
		if (ask.tab() == Tab.ON_THE_WAY) {
			return List.of();
		}
		Window window = ask.window();
		Instant soon = clock.instant().plus(properties.departingSoon());
		return rides.find(new Query(passengerId, ask.originIds(), ask.destinationIds(), window.start(), window.end(),
				window.semantics() == Semantics.ARRIVE_BY, target(window), ask.seats(), ask.vehicleCategory(),
				ask.cashOnly(), publishedAfter(ask), ask.limits() == Tab.SCHEDULED ? soon : null,
				ask.limits() == Tab.DEPARTING_SOON ? soon : null, ask.rideIds(), ask.maxSections()));
	}

	private List<Section> underWay(UUID passengerId, Ask ask) {
		return ask.tab() == Tab.SCHEDULED || ask.tab() == Tab.DEPARTING_SOON ? List.of()
				: rides.findOnTheWay(new OnTheWayQuery(passengerId, ask.originIds(), ask.destinationIds(), ask.seats(),
						ask.vehicleCategory(), ask.cashOnly(), publishedAfter(ask), ask.rideIds(), ask.maxSections()));
	}

	private Instant publishedAfter(Ask ask) {
		return ask.limits() == Tab.NEW ? clock.instant().minus(properties.newlyPublished()) : null;
	}

	/** Of the rides under way, only the sections that can be joined now with an estimate inside the window. */
	private static Map<Section, Joining> candidates(List<Section> scheduled, List<Section> underWay,
			Map<JoinableRides.Section, Answer> answers, Window window) {
		Map<Section, Joining> joinable = new LinkedHashMap<>();
		for (Section section : underWay) {
			Joining joining = answers.get(OfferedSections.asked(section)).joining();
			if (joining == null) {
				continue;
			}
			Instant at = window.semantics() == Semantics.ARRIVE_BY ? joining.dropoffAt() : joining.pickupAt();
			if (!at.isBefore(window.start()) && !at.isAfter(window.end())) {
				joinable.put(section, joining);
			}
		}
		// The later state counts for a ride that was found twice.
		Set<UUID> started = joinable.keySet().stream().map(section -> section.ride().id()).collect(Collectors.toSet());
		Map<Section, Joining> candidates = new LinkedHashMap<>();
		scheduled.stream()
			.filter(section -> !started.contains(section.ride().id()))
			.forEach(section -> candidates.put(section, null));
		candidates.putAll(joinable);
		return candidates;
	}

	/** The time results should be near. */
	static Instant target(Window window) {
		return switch (window.semantics()) {
			case LEAVE_AFTER -> window.start();
			case ARRIVE_BY -> window.end();
			case AROUND -> window.start().plus(Duration.between(window.start(), window.end()).dividedBy(2));
		};
	}

	/**
	 * How somebody wants to travel.
	 *
	 * @param ends with {@code null} for either side: anywhere, only together with {@code rideIds}
	 * @param maxFarePerSeat {@code null} for any, like {@code vehicleCategory} and {@code rideIds}
	 * @param tab decides whether rides are wanted before they start, on their way, or both ({@code null})
	 * @param limits the tab whose limits on publishing and departure apply, or {@code null}
	 * @param maxSections the most pairs of stops to read, nearest to the wanted time first
	 */
	record Ask(Ends ends, Window window, int seats, String vehicleCategory, boolean cashOnly, Money maxFarePerSeat,
			Tab tab, Tab limits, Collection<UUID> rideIds, int maxSections) {

		private Set<UUID> originIds() {
			return ends.origins() == null ? null : ends.origins().keySet();
		}

		private Set<UUID> destinationIds() {
			return ends.destinations() == null ? null : ends.destinations().keySet();
		}

		private boolean affords(Offered section) {
			return (!cashOnly || section.paymentMethods().contains(PaymentMethod.CASH))
					&& (maxFarePerSeat == null || !section.price().farePerSeat().isGreaterThan(maxFarePerSeat));
		}

	}

}
