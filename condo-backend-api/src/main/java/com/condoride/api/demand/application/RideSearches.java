package com.condoride.api.demand.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.JoinableRides;
import com.condoride.api.booking.application.JoinableRides.Answer;
import com.condoride.api.booking.application.JoinableRides.Joining;
import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.booking.application.RideBookings.Confirmed;
import com.condoride.api.demand.application.DiscoveryViews.CandidateType;
import com.condoride.api.demand.application.DiscoveryViews.EmptyAction;
import com.condoride.api.demand.application.DiscoveryViews.EmptyState;
import com.condoride.api.demand.application.DiscoveryViews.ResultDriver;
import com.condoride.api.demand.application.DiscoveryViews.ResultRoute;
import com.condoride.api.demand.application.DiscoveryViews.RideResult;
import com.condoride.api.demand.application.DiscoveryViews.SearchPage;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.application.SearchCommands.Criteria;
import com.condoride.api.demand.application.SearchCommands.PaymentPreference;
import com.condoride.api.demand.application.SearchCommands.SearchRequest;
import com.condoride.api.demand.application.SearchCommands.Semantics;
import com.condoride.api.demand.application.SearchCommands.Spot;
import com.condoride.api.demand.application.SearchCommands.Tab;
import com.condoride.api.demand.application.SearchCommands.Window;
import com.condoride.api.demand.application.WalkableStops.Ends;
import com.condoride.api.demand.domain.Ranking;
import com.condoride.api.demand.domain.Ranking.Entry;
import com.condoride.api.demand.domain.Ranking.Wish;
import com.condoride.api.demand.infrastructure.SearchStore;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.ride.application.RideSearch;
import com.condoride.api.ride.application.RideSearch.Offer;
import com.condoride.api.ride.application.RideSearch.OnTheWayQuery;
import com.condoride.api.ride.application.RideSearch.Query;
import com.condoride.api.ride.application.RideSearch.Section;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.safety.application.Ratings;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;

/**
 * Browse (product requirements §10.4, technical design §9). The first page ranks every match and stores the order with
 * the search; later pages follow that order, so nothing is repeated or skipped while rides fill up or fares change.
 * Every page checks its rides again: one that can no longer be booked is dropped.
 */
@Service
public class RideSearches {

	static final int DEFAULT_LIMIT = 20;

	static final Duration MAX_WINDOW = Duration.ofDays(7);

	static final Duration MAX_AHEAD = Duration.ofDays(30);

	/** The least walking, then the earliest. */
	private static final Comparator<Match> BEST_SECTION = Comparator.comparingInt(Match::walk)
		.thenComparing(match -> match.offered().pickupAt())
		.thenComparing(match -> match.offered().dropoffAt())
		.thenComparing(match -> match.offered().section().pickup().seq())
		.thenComparing(match -> match.offered().section().dropoff().seq());

	private final RideSearch rides;

	private final RideBookings bookings;

	private final JoinableRides joinableRides;

	private final Ratings ratings;

	private final OfferedSections sections;

	private final WalkableStops stops;

	private final PlaceCatalog places;

	private final SearchStore searches;

	private final RateLimiter rateLimiter;

	private final DemandProperties properties;

	private final JsonMapper json;

	private final Clock clock;

	RideSearches(RideSearch rides, RideBookings bookings, JoinableRides joinableRides, Ratings ratings,
			OfferedSections sections, WalkableStops stops, PlaceCatalog places, SearchStore searches,
			RateLimiter rateLimiter, DemandProperties properties, JsonMapper json, Clock clock) {
		this.rides = rides;
		this.bookings = bookings;
		this.joinableRides = joinableRides;
		this.ratings = ratings;
		this.sections = sections;
		this.stops = stops;
		this.places = places;
		this.searches = searches;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.json = json;
		this.clock = clock;
	}

	public SearchPage search(UUID passengerId, SearchRequest request) {
		rateLimiter.hit("demand:search:" + passengerId, properties.searchesPerUser());
		Criteria criteria = request.criteria();
		validate(criteria);
		int limit = request.limit() == null ? DEFAULT_LIMIT : request.limit();
		String fingerprint = fingerprint(request);
		return request.cursor() == null || request.cursor().isBlank()
				? firstPage(passengerId, criteria, request.tab(), limit, fingerprint)
				: nextPage(passengerId, criteria, request.cursor(), limit, fingerprint);
	}

	private SearchPage firstPage(UUID passengerId, Criteria criteria, Tab tab, int limit, String fingerprint) {
		Window window = window(criteria.window());
		Map<UUID, Match> matches = matches(passengerId, criteria, window, tab, tab, null);
		UUID searchId = Ids.newId();
		Wish wish = new Wish(target(window), Duration.between(window.start(), window.end()).dividedBy(2),
				maxWalk(criteria));
		List<UUID> order = Ranking
			.order(matches.values().stream().map(match -> entry(match, window)).toList(), wish, properties.weights(),
					searchId)
			.stream()
			.limit(properties.maxResults())
			.toList();
		searches.insert(searchId, passengerId, json.writeValueAsString(new Logged(tab, coarse(criteria, window))),
				properties.weights().version(), matches.size(), json.writeValueAsString(order), clock.instant());
		return page(searchId, criteria, window, tab, order, 0, matches, limit, fingerprint);
	}

	private SearchPage nextPage(UUID passengerId, Criteria criteria, String cursor, int limit, String fingerprint) {
		List<String> parts = Cursors.decode(cursor, 3);
		UUID searchId;
		int offset;
		try {
			searchId = UUID.fromString(parts.get(0));
			offset = Integer.parseInt(parts.get(1));
		}
		catch (IllegalArgumentException ex) {
			throw invalidCursor();
		}
		if (offset < 0 || !fingerprint.equals(parts.get(2))) {
			throw invalidCursor();
		}
		var search = searches.find(searchId, passengerId).orElseThrow(RideSearches::invalidCursor);
		Logged logged = json.readValue(search.criteria(), Logged.class);
		List<UUID> order = List.of(json.readValue(search.rideIds(), UUID[].class));
		// All of them, not only this page: CHEAPEST is about the whole search. The tab was applied on the first page, but
		// a ride may have started since: then it stays only in a tab that shows rides on their way.
		Map<UUID, Match> matches = matches(passengerId, criteria, logged.criteria().window(), logged.tab(), null, order);
		return page(searchId, criteria, logged.criteria().window(), logged.tab(), order, offset, matches, limit,
				fingerprint);
	}

	private SearchPage page(UUID searchId, Criteria criteria, Window window, Tab tab, List<UUID> order, int offset,
			Map<UUID, Match> matches, int limit, String fingerprint) {
		List<Match> page = new ArrayList<>();
		String nextCursor = null;
		for (int i = offset; i < order.size(); i++) {
			Match match = matches.get(order.get(i));
			if (match == null) {
				continue;
			}
			if (page.size() == limit) {
				nextCursor = Cursors.encode(searchId.toString(), Integer.toString(i), fingerprint);
				break;
			}
			page.add(match);
		}
		EmptyState empty = page.isEmpty() ? new EmptyState("NO_MATCH", helpful(criteria, window, tab)) : null;
		return new SearchPage(searchId, results(page, matches.values(), window, criteria.seats()), empty, nextCursor);
	}

	/**
	 * The best section of each ride that fits, by ride id.
	 *
	 * @param tab decides whether rides are wanted before they start, on their way, or both
	 * @param limits the tab whose limits on publishing and departure apply, or {@code null}
	 */
	private Map<UUID, Match> matches(UUID passengerId, Criteria criteria, Window window, Tab tab, Tab limits,
			Collection<UUID> rideIds) {
		// Checks the places too, so an unknown one is refused in every tab.
		Ends ends = stops.of(criteria, maxWalk(criteria));
		Instant now = clock.instant();
		Instant soon = now.plus(properties.departingSoon());
		boolean cashOnly = criteria.paymentPreference() == PaymentPreference.CASH;
		Instant publishedAfter = limits == Tab.NEW ? now.minus(properties.newlyPublished()) : null;
		List<Section> scheduled = tab == Tab.ON_THE_WAY ? List.of() : rides.find(new Query(passengerId,
				ends.origins().keySet(), ends.destinations().keySet(), window.start(), window.end(), window.semantics() == Semantics.ARRIVE_BY,
				target(window), criteria.seats(), criteria.vehicleCategory(),
				cashOnly, publishedAfter, limits == Tab.SCHEDULED ? soon : null, limits == Tab.DEPARTING_SOON ? soon : null,
				rideIds, properties.maxSections()));
		// After the others: a ride that starts in between is then found here, not lost.
		Map<Section, Joining> onTheWay = tab == Tab.SCHEDULED || tab == Tab.DEPARTING_SOON ? Map.of()
				: joinable(passengerId, rides.findOnTheWay(new OnTheWayQuery(passengerId, ends.origins().keySet(),
						ends.destinations().keySet(), criteria.seats(), criteria.vehicleCategory(), cashOnly,
						publishedAfter, rideIds, properties.maxSections())), window, criteria.seats());
		// The later state counts for one that was found twice.
		Set<UUID> started = onTheWay.keySet().stream().map(section -> section.ride().id()).collect(Collectors.toSet());
		List<Section> candidates = Stream
			.concat(scheduled.stream().filter(section -> !started.contains(section.ride().id())),
					onTheWay.keySet().stream())
			.toList();
		List<Offered> offered = sections.valid(candidates, criteria.seats())
			.stream()
			.map(section -> section.joinedAs(onTheWay.get(section.section())))
			.filter(section -> !cashOnly || section.paymentMethods().contains(PaymentMethod.CASH))
			.filter(section -> criteria.maxFarePerSeat() == null
					|| !section.price().farePerSeat().isGreaterThan(criteria.maxFarePerSeat()))
			.toList();
		if (offered.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Confirmed> confirmed = bookings
			.confirmed(offered.stream().map(Offered::rideId).collect(Collectors.toSet()));
		return offered.stream()
			.map(section -> new Match(section, ends.origins().get(section.section().pickup().placeId()),
					ends.destinations().get(section.section().dropoff().placeId()), confirmed.get(section.rideId())))
			.collect(Collectors.toMap(match -> match.offered().rideId(), Function.identity(),
					BinaryOperator.minBy(BEST_SECTION)));
	}

	/** The sections the passenger can ask to join now, with an estimate inside the window; same order. */
	private Map<Section, Joining> joinable(UUID passengerId, List<Section> candidates, Window window, int seats) {
		Map<JoinableRides.Section, Answer> answers = joinableRides.ask(passengerId,
				candidates.stream().map(OfferedSections::asked).toList(), seats);
		Map<Section, Joining> joinable = new LinkedHashMap<>();
		for (Section section : candidates) {
			Joining joining = answers.get(OfferedSections.asked(section)).joining();
			if (joining == null) {
				continue;
			}
			Instant at = window.semantics() == Semantics.ARRIVE_BY ? joining.dropoffAt() : joining.pickupAt();
			if (!at.isBefore(window.start()) && !at.isAfter(window.end())) {
				joinable.put(section, joining);
			}
		}
		return joinable;
	}

	private List<RideResult> results(List<Match> page, Collection<Match> all, Window window, int seats) {
		if (page.isEmpty()) {
			return List.of();
		}
		Map<UUID, StopPlace> stopPlaces = places.findAll(page.stream()
			.flatMap(match -> Stream.of(match.offered().section().pickup(), match.offered().section().dropoff()))
			.map(RideSearch.Point::placeId)
			.collect(Collectors.toSet()));
		Map<UUID, Double> averages = ratings.averages(
				page.stream().map(match -> match.offered().section().ride().driverId()).collect(Collectors.toSet()));
		var fares = all.stream().mapToLong(Match::fareMinor).summaryStatistics();
		return page.stream().map(match -> {
			Offered offered = match.offered();
			Offer ride = offered.section().ride();
			boolean cheapest = fares.getMin() < fares.getMax() && match.fareMinor() == fares.getMin();
			return new RideResult(offered.onTheWay() ? CandidateType.EN_ROUTE_RIDE : CandidateType.PUBLISHED_RIDE,
					ride.id(), ResultRoute.of(offered.route()),
					OfferedSections.stop(offered.section().pickup(),
							stopPlaces.get(offered.section().pickup().placeId()), match.originWalk(),
							offered.pickupAt()),
					OfferedSections.stop(offered.section().dropoff(),
							stopPlaces.get(offered.section().dropoff().placeId()), match.destinationWalk(),
							offered.dropoffAt()),
					OfferedSections.vehicle(offered.vehicle()),
					new ResultDriver(offered.driverFirstName(), true, averages.get(ride.driverId())),
					offered.section().seatsFree(), offered.price().farePerSeat(), offered.price().total(),
					offered.paymentMethods(), ride.departureCommitment(),
					OfferedSections.conditional(ride, offered.onTheWay(), match.confirmed()),
					offered.onTheWay() ? offered.joining().enRoute() : null, sections.tabs(ride, offered.onTheWay(), true),
					reasons(match, window, cheapest, seats));
		}).toList();
	}

	private static List<String> reasons(Match match, Window window, boolean cheapest, int seats) {
		List<String> reasons = new ArrayList<>();
		reasons.add(window.semantics() == Semantics.ARRIVE_BY ? "ARRIVES_IN_WINDOW" : "PICKUP_IN_WINDOW");
		if (match.originWalk() > 0) {
			reasons.add("WALK_" + match.originWalk() + "M");
		}
		if (cheapest) {
			reasons.add("CHEAPEST");
		}
		if (match.fillsMinimum(seats)) {
			reasons.add("FILLS_MINIMUM");
		}
		return List.copyOf(reasons);
	}

	// ---------------------------------------------------------------------------------------------- criteria

	private static void validate(Criteria criteria) {
		FieldErrors errors = new FieldErrors();
		checkSpot(criteria.origin(), "criteria.origin", errors);
		checkSpot(criteria.destination(), "criteria.destination", errors);
		if (criteria.origin().placeId() != null && criteria.origin().placeId().equals(criteria.destination().placeId())) {
			errors.add("criteria.destination", "must differ from the origin");
		}
		Money maximum = criteria.maxFarePerSeat();
		if (maximum != null && (maximum.isNegative() || !Money.ETB.equals(maximum.currency()))) {
			errors.add("criteria.maxFarePerSeat", "must be an amount in ETB");
		}
		errors.throwIfAny();
	}

	private static void checkSpot(Spot spot, String field, FieldErrors errors) {
		if ((spot.placeId() == null) == (spot.point() == null)) {
			errors.add(field, "give either placeId or point");
		}
	}

	private Window window(Window requested) {
		Instant now = clock.instant();
		if (requested == null) {
			return new Window(now, LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA)
				.plusDays(2)
				.atStartOfDay(TimeConfig.ADDIS_ABABA)
				.toInstant()
				.minusMillis(1), Semantics.LEAVE_AFTER);
		}
		FieldErrors errors = new FieldErrors();
		if (!requested.end().isAfter(requested.start())) {
			errors.add("criteria.window.end", "must be after the start");
		}
		else if (Duration.between(requested.start(), requested.end()).compareTo(MAX_WINDOW) > 0) {
			errors.add("criteria.window.end", "must be at most " + MAX_WINDOW.toDays() + " days after the start");
		}
		else if (!requested.end().isAfter(now)) {
			errors.add("criteria.window.end", "must be in the future");
		}
		if (requested.start().isAfter(now.plus(MAX_AHEAD))) {
			errors.add("criteria.window.start", "must be within the next " + MAX_AHEAD.toDays() + " days");
		}
		errors.throwIfAny();
		return new Window(requested.start(), requested.end(),
				requested.semantics() == null ? Semantics.LEAVE_AFTER : requested.semantics());
	}

	/** The time results should be near. */
	private static Instant target(Window window) {
		return switch (window.semantics()) {
			case LEAVE_AFTER -> window.start();
			case ARRIVE_BY -> window.end();
			case AROUND -> window.start().plus(Duration.between(window.start(), window.end()).dividedBy(2));
		};
	}

	private int maxWalk(Criteria criteria) {
		return criteria.maxWalkMeters() == null ? properties.defaultWalkMeters() : criteria.maxWalkMeters();
	}

	private List<EmptyAction> helpful(Criteria criteria, Window window, Tab tab) {
		List<EmptyAction> actions = new ArrayList<>();
		// Rides on their way come now: for them only a window that starts later can be too narrow.
		if (Duration.between(window.start(), window.end()).compareTo(MAX_WINDOW) < 0
				&& (tab != Tab.ON_THE_WAY || window.start().isAfter(clock.instant()))) {
			actions.add(EmptyAction.WIDEN_WINDOW);
		}
		if (maxWalk(criteria) < SearchCommands.MAX_WALK) {
			actions.add(EmptyAction.INCREASE_WALK);
		}
		return actions;
	}

	/** What is stored: the window that was used, and exact points only to about 100 m. */
	private static Criteria coarse(Criteria criteria, Window window) {
		return new Criteria(coarse(criteria.origin()), coarse(criteria.destination()), window, criteria.seats(),
				criteria.vehicleCategory(), criteria.maxFarePerSeat(), criteria.maxWalkMeters(),
				criteria.paymentPreference());
	}

	private static Spot coarse(Spot spot) {
		return spot.point() == null ? spot : new Spot(null,
				new LatLng(Math.round(spot.point().lat() * 1000) / 1000.0, Math.round(spot.point().lng() * 1000) / 1000.0));
	}

	/** Ties a cursor to the criteria and tab it was made for. */
	private String fingerprint(SearchRequest request) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
				.digest(json.writeValueAsString(new Logged(request.tab(), request.criteria()))
					.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash, 0, 8);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static ApiException invalidCursor() {
		return new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
	}

	private static Entry entry(Match match, Window window) {
		var section = match.offered().section();
		return new Entry(section.ride().id(), section.ride().departureAt(),
				window.semantics() == Semantics.ARRIVE_BY ? match.offered().dropoffAt() : match.offered().pickupAt(),
				match.originWalk(), match.destinationWalk(), match.fareMinor(), match.fill());
	}

	/** {@code demand.match_searches.criteria}. */
	record Logged(Tab tab, Criteria criteria) {
	}

	/** @param confirmed {@code null} without bookings */
	private record Match(Offered offered, int originWalk, int destinationWalk, Confirmed confirmed) {

		int walk() {
			return originWalk + destinationWalk;
		}

		long fareMinor() {
			return offered.price().farePerSeat().amountMinor();
		}

		private int passengers() {
			return confirmed == null ? 0 : confirmed.passengers();
		}

		private long revenueMinor() {
			return confirmed == null ? 0 : confirmed.revenueMinor();
		}

		private boolean stillConditional() {
			return !offered.onTheWay()
					&& offered.section().ride().departureCommitment() == DepartureCommitment.CONDITIONAL;
		}

		/** Conditional: how close to the minimum, the part furthest from it. Guaranteed or under way: how full. */
		double fill() {
			Offer ride = offered.section().ride();
			if (!stillConditional()) {
				return (double) passengers() / ride.seatsTotal();
			}
			double byPassengers = ride.minimumPassengers() == null ? 1 : (double) passengers() / ride.minimumPassengers();
			double byRevenue = ride.minimumJourneyRevenue() == null ? 1
					: (double) revenueMinor() / ride.minimumJourneyRevenue().amountMinor();
			return Math.min(byPassengers, byRevenue);
		}

		/** This booking would make a conditional ride depart that is still short of its minimum. */
		boolean fillsMinimum(int seats) {
			Offer ride = offered.section().ride();
			return stillConditional() && fill() < 1
					&& (ride.minimumPassengers() == null || passengers() + seats >= ride.minimumPassengers())
					&& (ride.minimumJourneyRevenue() == null || revenueMinor()
							+ offered.price().total().amountMinor() >= ride.minimumJourneyRevenue().amountMinor());
		}

	}

}
