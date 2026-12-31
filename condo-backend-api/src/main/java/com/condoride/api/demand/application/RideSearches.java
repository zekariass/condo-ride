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
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.admin.application.Rules.Values;
import com.condoride.api.admin.application.Rules;
import com.condoride.api.demand.application.DiscoveryViews.CandidateType;
import com.condoride.api.demand.application.DiscoveryViews.EmptyAction;
import com.condoride.api.demand.application.DiscoveryViews.EmptyState;
import com.condoride.api.demand.application.DiscoveryViews.ResultDriver;
import com.condoride.api.demand.application.DiscoveryViews.ResultRoute;
import com.condoride.api.demand.application.DiscoveryViews.RideResult;
import com.condoride.api.demand.application.DiscoveryViews.SearchPage;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.demand.application.RideMatcher.Ask;
import com.condoride.api.demand.application.SearchCommands.Criteria;
import com.condoride.api.demand.application.SearchCommands.PaymentPreference;
import com.condoride.api.demand.application.SearchCommands.SearchRequest;
import com.condoride.api.demand.application.SearchCommands.Semantics;
import com.condoride.api.demand.application.SearchCommands.SmartSearchRequest;
import com.condoride.api.demand.application.SearchCommands.Sort;
import com.condoride.api.demand.application.SearchCommands.Spot;
import com.condoride.api.demand.application.SearchCommands.Tab;
import com.condoride.api.demand.application.SearchCommands.Window;
import com.condoride.api.demand.application.WalkableStops.Ends;
import com.condoride.api.demand.domain.Ranking.Weights;
import com.condoride.api.demand.domain.Ranking;
import com.condoride.api.demand.domain.Ranking.Entry;
import com.condoride.api.demand.domain.Ranking.Ranked;
import com.condoride.api.demand.domain.Ranking.Wish;
import com.condoride.api.demand.infrastructure.SearchStore;
import com.condoride.api.demand.infrastructure.SearchStore.SearchPath;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.ride.application.Punctuality;
import com.condoride.api.ride.application.Punctuality.Tally;
import com.condoride.api.ride.application.RideSearch;
import com.condoride.api.ride.application.RideSearch.Offer;
import com.condoride.api.safety.application.Ratings;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Service;

/**
 * Browse and Smart search (product requirements §10.4, §10.5, technical design §9): the same rides in the same order.
 * The first page ranks every match and stores the order with the search; later pages follow that order, so nothing is
 * repeated or skipped while rides fill up or fares change. Every page checks its rides again: one that can no longer be
 * booked is dropped.
 */
@Service
public class RideSearches {

	/** After every driver with a rating that shows. */
	private static final Ratings.Shown UNRATED = new Ratings.Shown(0, 0);

	/** The {@link com.condoride.api.admin.application.Rule} with the weights of {@link Ranking}. */
	static final String RANKING = "ranking";

	static final int DEFAULT_LIMIT = 20;

	static final Duration MAX_WINDOW = Duration.ofDays(7);

	static final Duration MAX_AHEAD = Duration.ofDays(30);

	private final RideMatcher matcher;

	private final Punctuality punctuality;

	private final Ratings ratings;

	private final OfferedSections sections;

	private final WalkableStops stops;

	private final PlaceCatalog places;

	private final RouteCatalog routes;

	private final SearchStore searches;

	private final RateLimiter rateLimiter;

	private final DemandProperties properties;

	private final Rules rules;

	private final JsonMapper json;

	private final Clock clock;

	RideSearches(RideMatcher matcher, Punctuality punctuality, Ratings ratings, OfferedSections sections,
			WalkableStops stops, PlaceCatalog places, RouteCatalog routes, SearchStore searches, RateLimiter rateLimiter,
			DemandProperties properties, Rules rules, JsonMapper json, Clock clock) {
		this.matcher = matcher;
		this.punctuality = punctuality;
		this.ratings = ratings;
		this.sections = sections;
		this.stops = stops;
		this.places = places;
		this.routes = routes;
		this.searches = searches;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.rules = rules;
		this.json = json;
		this.clock = clock;
	}

	/** Browse. */
	public SearchPage search(UUID passengerId, SearchRequest request) {
		return search(passengerId, SearchPath.BROWSE, request.criteria(), request.tab(), request.sort(),
				request.limit(), request.cursor());
	}

	/** The same rides in the same order, with what speaks for and against each of them. */
	public SearchPage smartSearch(UUID passengerId, SmartSearchRequest request) {
		return search(passengerId, SearchPath.SMART_SEARCH, request.criteria(), null, request.sort(),
				request.limit(), request.cursor());
	}

	/**
	 * Runs a Smart search of this passenger again, as a new one.
	 *
	 * @param cursor of a page that an earlier call returned, together with that page's search id: goes on there instead
	 */
	public SearchPage smartSearchAgain(UUID passengerId, UUID searchId, Integer limit, String cursor) {
		limitRate(passengerId);
		Logged logged = searches.find(searchId, passengerId, SearchPath.SMART_SEARCH)
			.map(search -> json.readValue(search.criteria(), Logged.class))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		return page(asked(passengerId, SearchPath.SMART_SEARCH, logged, limit), cursor);
	}

	private SearchPage search(UUID passengerId, SearchPath path, Criteria criteria, Tab tab, Sort sort, Integer limit,
			String cursor) {
		limitRate(passengerId);
		validate(criteria);
		return page(asked(passengerId, path, new Logged(tab, sort, criteria), limit), cursor);
	}

	private Asked asked(UUID passengerId, SearchPath path, Logged wanted, Integer limit) {
		return new Asked(passengerId, path, wanted.criteria(), wanted.tab(),
				wanted.sort() == null ? Sort.BEST_MATCH : wanted.sort(), limit(limit), fingerprint(wanted));
	}

	private void limitRate(UUID passengerId) {
		rateLimiter.hit("demand:search:" + passengerId, properties.searchesPerUser());
	}

	private static int limit(Integer requested) {
		return requested == null ? DEFAULT_LIMIT : requested;
	}

	private SearchPage page(Asked asked, String cursor) {
		return cursor == null || cursor.isBlank() ? firstPage(asked) : nextPage(asked, cursor);
	}

	/**
	 * The ride between exactly these stops that comes nearest to {@code target}; nothing is logged as a search.
	 *
	 * @param driverId whose rides go before any others
	 */
	Optional<RideResult> nearest(UUID passengerId, UUID pickupPlaceId, UUID dropoffPlaceId, Window window, int seats,
			UUID driverId) {
		Instant target = RideMatcher.target(window);
		Map<UUID, Match> matches = matcher.matches(passengerId,
				new Ask(new Ends(Map.of(pickupPlaceId, 0), Map.of(dropoffPlaceId, 0)), window, seats, null, false, null,
						null, null, null, properties.maxSections()));
		return matches.values()
			.stream()
			.filter(match -> !match.offered().onTheWay())
			.min(Comparator.comparing((Match match) -> !match.ride().driverId().equals(driverId))
				.thenComparing(match -> Duration.between(target, match.offered().pickupAt()).abs())
				.thenComparing(match -> match.offered().rideId()))
			.map(match -> results(List.of(new Ranked(match.offered().rideId(), 0)), matches,
					new Explanations(window, seats, matches.values(), Map.of(), null), false)
				.getFirst());
	}

	private SearchPage firstPage(Asked asked) {
		Window window = window(asked.criteria().window());
		Ends ends = stops.of(asked.criteria(), maxWalk(asked.criteria()));
		Map<UUID, Match> matches = matches(asked, ends, window, asked.tab(), null);
		Map<UUID, Tally> starts = starts(matches.values());
		UUID searchId = Ids.newId();
		Wish wish = new Wish(RideMatcher.target(window), Duration.between(window.start(), window.end()).dividedBy(2),
				maxWalk(asked.criteria()));
		Map<UUID, Ratings.Tally> rated = ratings.tallies(drivers(matches.values()));
		Weights weights = weights();
		List<Ranked> order = Ranking
			.order(matches.values().stream().map(match -> entry(match, window, starts, rated)).toList(), wish,
					weights, searchId)
			.stream()
			.sorted(by(asked.sort(), matches))
			.limit(properties.maxResults())
			.toList();
		Set<UUID> served = routes.between(ends.origins().keySet(), ends.destinations().keySet());
		searches.insert(searchId, asked.passengerId(), asked.path(),
				json.writeValueAsString(new Logged(asked.tab(), asked.sort(), coarse(asked.criteria(), window))),
				weights.version(), matches.size(), json.writeValueAsString(order), served.size(),
				clock.instant());
		searches.insertRoutes(searchId, asked.passengerId(), served, asked.criteria().seats(), window.start(),
				window.end());
		return page(searchId, asked, window, order, 0, matches, starts);
	}

	/** Equal ones stay as the ranking has them. */
	private Comparator<Ranked> by(Sort sort, Map<UUID, Match> matches) {
		return switch (sort) {
			case BEST_MATCH -> (one, other) -> 0;
			case EARLIEST -> Comparator.comparing(ranked -> matches.get(ranked.rideId()).offered().pickupAt());
			case CHEAPEST -> Comparator.comparingLong(ranked -> matches.get(ranked.rideId()).fareMinor());
			case MOST_SEATS -> Comparator
				.comparingInt((Ranked ranked) -> matches.get(ranked.rideId()).offered().section().seatsFree())
				.reversed();
			case TOP_RATED -> {
				Map<UUID, Ratings.Shown> shownRatings = ratings.shown(drivers(matches.values()));
				yield Comparator
					.comparingDouble(
							(Ranked ranked) -> shownRatings
								.getOrDefault(matches.get(ranked.rideId()).ride().driverId(), UNRATED)
								.average())
					.reversed();
			}
		};
	}

	private Weights weights() {
		Values now = rules.current(RANKING);
		return new Weights(now.version(), now.get("time"), now.get("originWalk"), now.get("destinationWalk"),
				now.get("fare"), now.get("reliability"), now.get("fill"));
	}

	private SearchPage nextPage(Asked asked, String cursor) {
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
		if (offset < 0 || !asked.fingerprint().equals(parts.get(2))) {
			throw invalidCursor();
		}
		var search = searches.find(searchId, asked.passengerId(), asked.path())
			.orElseThrow(RideSearches::invalidCursor);
		Logged logged = json.readValue(search.criteria(), Logged.class);
		List<Ranked> order = List.of(json.readValue(search.results(), Ranked[].class));
		// All of them, not only this page: CHEAPEST is about the whole search. The tab was applied on the first page, but
		// a ride may have started since: then it stays only in a tab that shows rides on their way.
		Map<UUID, Match> matches = matches(asked, stops.of(asked.criteria(), maxWalk(asked.criteria())),
				logged.criteria().window(), null,
				order.stream().map(Ranked::rideId).toList());
		return page(searchId, asked, logged.criteria().window(), order, offset, matches,
				asked.explained() ? starts(matches.values()) : Map.of());
	}

	/** @param limits the tab whose limits on publishing and departure apply, or {@code null} */
	private Map<UUID, Match> matches(Asked asked, Ends ends, Window window, Tab limits, List<UUID> rideIds) {
		Criteria criteria = asked.criteria();
		return matcher.matches(asked.passengerId(),
				new Ask(ends, window, criteria.seats(), criteria.vehicleCategory(),
						criteria.paymentPreference() == PaymentPreference.CASH, criteria.maxFarePerSeat(), asked.tab(),
						limits, rideIds, properties.maxSections()));
	}

	private Map<UUID, Tally> starts(Collection<Match> matches) {
		return punctuality.of(drivers(matches));
	}

	private static Set<UUID> drivers(Collection<Match> matches) {
		return matches.stream().map(match -> match.ride().driverId()).collect(Collectors.toSet());
	}

	private SearchPage page(UUID searchId, Asked asked, Window window, List<Ranked> order, int offset,
			Map<UUID, Match> matches, Map<UUID, Tally> starts) {
		List<Ranked> page = new ArrayList<>();
		String nextCursor = null;
		for (int i = offset; i < order.size(); i++) {
			if (!matches.containsKey(order.get(i).rideId())) {
				continue;
			}
			if (page.size() == asked.limit()) {
				nextCursor = Cursors.encode(searchId.toString(), Integer.toString(i), asked.fingerprint());
				break;
			}
			page.add(order.get(i));
		}
		EmptyState empty = page.isEmpty()
				? new EmptyState("NO_MATCH", helpful(asked.criteria(), window, asked.tab())) : null;
		Explanations explanations = new Explanations(window, asked.criteria().seats(), matches.values(), starts,
				order.size() > 1 ? best(order) : null);
		int rideCount = (int) order.stream().filter(ranked -> matches.containsKey(ranked.rideId())).count();
		return new SearchPage(searchId, rideCount, results(page, matches, explanations, asked.explained()), empty, nextCursor);
	}

	/** Whatever the order. */
	private static UUID best(List<Ranked> order) {
		// Of equal ones the first, on every page.
		return order.stream().reduce((one, other) -> other.score() > one.score() ? other : one).orElseThrow().rideId();
	}

	private List<RideResult> results(List<Ranked> page, Map<UUID, Match> matches, Explanations explanations,
			boolean explained) {
		if (page.isEmpty()) {
			return List.of();
		}
		List<Match> shown = page.stream().map(ranked -> matches.get(ranked.rideId())).toList();
		Map<UUID, StopPlace> stopPlaces = places.findAll(shown.stream()
			.flatMap(match -> Stream.of(match.offered().section().pickup(), match.offered().section().dropoff()))
			.map(RideSearch.Point::placeId)
			.collect(Collectors.toSet()));
		Map<UUID, Ratings.Shown> shownRatings = ratings
			.shown(shown.stream().map(match -> match.ride().driverId()).collect(Collectors.toSet()));
		ToIntFunction<String> waitMinutes = sections.waitMinutes();
		return page.stream().map(ranked -> {
			Match match = matches.get(ranked.rideId());
			Offered offered = match.offered();
			Offer ride = match.ride();
			return new RideResult(offered.onTheWay() ? CandidateType.EN_ROUTE_RIDE : CandidateType.PUBLISHED_RIDE,
					ride.id(), ResultRoute.of(offered.route()),
					OfferedSections.stop(offered.section().pickup(),
							stopPlaces.get(offered.section().pickup().placeId()), match.originWalk(),
							offered.pickupAt()),
					OfferedSections.stop(offered.section().dropoff(),
							stopPlaces.get(offered.section().dropoff().placeId()), match.destinationWalk(),
							offered.dropoffAt()),
					OfferedSections.vehicle(offered.vehicle()),
					ResultDriver.of(offered.driverFirstName(), offered.driverPhotoId(), true, shownRatings.get(ride.driverId())),
					ride.seatsTotal(), offered.section().seatsFree(), offered.price().farePerSeat(), offered.price().total(),
					offered.paymentMethods(), ride.departureCommitment(),
					OfferedSections.conditional(ride, offered.onTheWay(), match.confirmed()),
					offered.onTheWay() ? offered.joining().enRoute() : null,
					offered.onTheWay() ? offered.joining().near() : null,
					waitMinutes.applyAsInt(ride.vehicleCategoryCode()), sections.tabs(ride, offered.onTheWay(), true),
					explained ? Math.round(ranked.score() * 100) / 100.0 : null,
					explained ? explanations.allReasons(match) : explanations.reasons(match),
					explained ? explanations.tradeOffs(match) : null);
		}).toList();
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

	private int maxWalk(Criteria criteria) {
		return criteria.maxWalkMeters() == null ? properties.defaultWalkMeters() : criteria.maxWalkMeters();
	}

	private List<EmptyAction> helpful(Criteria criteria, Window window, Tab tab) {
		List<EmptyAction> actions = new ArrayList<>();
		if (criteria.origin().placeId() != null && criteria.destination().placeId() != null) {
			actions.add(EmptyAction.CREATE_ROUTE_ALERT);
		}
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

	/** Ties a cursor to the criteria, tab and sort it was made for. */
	private String fingerprint(Logged wanted) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256")
				.digest(json.writeValueAsString(wanted).getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash, 0, 8);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static ApiException invalidCursor() {
		return new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
	}

	private static Entry entry(Match match, Window window, Map<UUID, Tally> starts, Map<UUID, Ratings.Tally> rated) {
		Tally tally = starts.getOrDefault(match.ride().driverId(), Tally.NONE);
		Ratings.Tally ratings = rated.getOrDefault(match.ride().driverId(), Ratings.Tally.NONE);
		return new Entry(match.ride().id(), match.ride().departureAt(),
				window.semantics() == Semantics.ARRIVE_BY ? match.offered().dropoffAt() : match.offered().pickupAt(),
				match.originWalk(), match.destinationWalk(), match.fareMinor(), tally.completed(), tally.onTime(),
				ratings.count(), ratings.stars(), match.fill());
	}

	/** {@code demand.match_searches.criteria}. @param sort {@code null} in older ones and for the best match first */
	record Logged(Tab tab, Sort sort, Criteria criteria) {
	}

	/** One request. @param fingerprint ties its cursors to the criteria, the tab and the sort */
	private record Asked(UUID passengerId, SearchPath path, Criteria criteria, Tab tab, Sort sort, int limit,
			String fingerprint) {

		boolean explained() {
			return path == SearchPath.SMART_SEARCH;
		}

	}

}
