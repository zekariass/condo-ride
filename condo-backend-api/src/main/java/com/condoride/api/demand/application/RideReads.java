package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BlockPickups;
import com.condoride.api.booking.application.CancellationTerms;
import com.condoride.api.booking.application.JoinableRides;
import com.condoride.api.booking.application.JoinableRides.Answer;
import com.condoride.api.booking.application.JoinableRides.Joining;
import com.condoride.api.booking.application.RepeatableRides;
import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.demand.application.DiscoveryViews.BlockPickupOffer;
import com.condoride.api.demand.application.DiscoveryViews.CancellationPolicy;
import com.condoride.api.demand.application.DiscoveryViews.CandidateType;
import com.condoride.api.demand.application.DiscoveryViews.Departure;
import com.condoride.api.demand.application.DiscoveryViews.NotBookableReason;
import com.condoride.api.demand.application.DiscoveryViews.PassengerStop;
import com.condoride.api.demand.application.DiscoveryViews.ResultDriver;
import com.condoride.api.demand.application.DiscoveryViews.ResultRoute;
import com.condoride.api.demand.application.DiscoveryViews.RideDetails;
import com.condoride.api.demand.application.OfferedSections.Offered;
import com.condoride.api.driver.application.PublishEligibility;
import com.condoride.api.driver.application.PublishEligibility.Blocker;
import com.condoride.api.driver.application.PublishEligibility.Standing;
import com.condoride.api.driver.application.PublishEligibility.Trip;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.geo.application.PlaceCatalog;
import com.condoride.api.geo.application.PlaceCatalog.StopPlace;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.ride.application.RideSearch;
import com.condoride.api.ride.application.RideSearch.Offer;
import com.condoride.api.ride.application.RideSearch.Point;
import com.condoride.api.ride.application.RideSearch.Section;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Segment;
import com.condoride.api.ride.application.Rides.Stop;
import com.condoride.api.safety.application.Ratings;

import org.springframework.stereotype.Service;

/** One ride, or one route's departures, as a passenger sees them before booking. Nothing here locks or reserves. */
@Service
public class RideReads {

	static final int MAX_DEPARTURES = 500;

	/** Anyone may look at these; other rides only with a booking on them. */
	private static final Set<RideStatus> VISIBLE = RideStatus.ACTIVE;

	private final Rides rides;

	private final RideSearch search;

	private final RideBookings bookings;

	private final JoinableRides joinableRides;

	private final Ratings ratings;

	private final OfferedSections sections;

	private final PublishEligibility eligibility;

	private final Vehicles vehicles;

	private final RouteCatalog routes;

	private final PlaceCatalog places;

	private final Fares fares;

	private final BlockPickups blocks;

	private final CancellationTerms cancellation;

	private final RepeatableRides repeats;

	private final Clock clock;

	RideReads(Rides rides, RideSearch search, RideBookings bookings, JoinableRides joinableRides, Ratings ratings,
			OfferedSections sections, PublishEligibility eligibility, Vehicles vehicles, RouteCatalog routes,
			PlaceCatalog places, Fares fares, BlockPickups blocks, CancellationTerms cancellation, RepeatableRides repeats,
			Clock clock) {
		this.rides = rides;
		this.search = search;
		this.bookings = bookings;
		this.joinableRides = joinableRides;
		this.ratings = ratings;
		this.sections = sections;
		this.eligibility = eligibility;
		this.vehicles = vehicles;
		this.routes = routes;
		this.places = places;
		this.fares = fares;
		this.blocks = blocks;
		this.cancellation = cancellation;
		this.repeats = repeats;
		this.clock = clock;
	}

	/**
	 * @param pickupPlaceId {@code null} for the first pickup, or the next one where a ride on its way can be joined
	 * @param dropoffPlaceId {@code null} for the last drop-off
	 */
	public RideDetails details(UUID passengerId, UUID rideId, UUID pickupPlaceId, UUID dropoffPlaceId, int seats) {
		Ride ride = visible(passengerId, rideId);
		boolean underWay = ride.status() == RideStatus.IN_PROGRESS;
		Answer joining = null;
		Section section = section(ride, pickupPlaceId, dropoffPlaceId);
		if (underWay) {
			List<Section> choices = pickupPlaceId != null ? List.of(section) : sectionsTo(ride, section.dropoff());
			Map<JoinableRides.Section, Answer> answers = ask(passengerId, choices, seats);
			// Without a wish: the next stop where it can be joined, because the first pickup is behind it.
			section = choices.stream()
				.filter(choice -> answers.get(OfferedSections.asked(choice)).yes())
				.findFirst()
				.orElse(section);
			joining = answers.get(OfferedSections.asked(section));
		}
		Offer offer = section.ride();
		Route route = routes.find(ride.routeVersionId()).orElseThrow().route();
		Price price = fares.price(OfferedSections.priced(section, route), seats);
		Trip trip = OfferedSections.trip(offer);
		Standing standing = eligibility.checkAll(List.of(trip)).get(trip);
		Blocker blocker = standing.eligibility().blocker();
		boolean open = RideStatus.NOT_STARTED.contains(ride.status());
		NotBookableReason reason = underWay ? reason(joining) : notBookable(ride, passengerId,
				open && blocker == null && route.active(), section.seatsFree() >= seats);
		List<PaymentMethod> paymentMethods = sections.paymentMethods(offer);
		// Before what another stop or fewer seats could solve.
		if (paymentMethods.isEmpty() && (reason == null || reason == NotBookableReason.NOT_REACHABLE
				|| reason == NotBookableReason.FULL)) {
			reason = offer.cashAllowed() ? NotBookableReason.CASH_NOT_AVAILABLE : NotBookableReason.NOT_AVAILABLE;
		}
		Joining joined = underWay && reason == null ? joining.joining() : null;
		boolean joinable = joined != null;
		Map<UUID, StopPlace> stopPlaces = stopPlaces(ride);
		return new RideDetails(underWay ? CandidateType.EN_ROUTE_RIDE : CandidateType.PUBLISHED_RIDE, rideId,
				ResultRoute.of(route),
				OfferedSections.stop(section.pickup(), stopPlaces.get(section.pickup().placeId()), null,
						joinable ? joined.pickupAt() : section.pickup().at()),
				OfferedSections.stop(section.dropoff(), stopPlaces.get(section.dropoff().placeId()), null,
						joinable ? joined.dropoffAt() : section.dropoff().at()),
				OfferedSections.vehicle(vehicles.find(ride.vehicleId()).orElseThrow()),
				ResultDriver.of(standing.driverFirstName(), standing.driverPhotoId(), blocker != Blocker.DRIVER_NOT_APPROVED,
						ratings.shown(List.of(ride.driverId())).get(ride.driverId())),
				offer.seatsTotal(), section.seatsFree(), price.farePerSeat(), price.total(), paymentMethods,
				ride.departureCommitment(),
				OfferedSections.conditional(offer, underWay, bookings.confirmed(List.of(rideId)).get(rideId)),
				joinable ? joined.enRoute() : null, sections.waitMinutes().applyAsInt(offer.vehicleCategoryCode()),
				open || joinable ? sections.tabs(offer, joinable, section.seatsFree() >= seats) : List.of(), List.of(),
				ride.status(), reason == null, reason, joinable, joinable ? joined.near() : null, ride.bookingCutoffAt(),
				stops(ride, stopPlaces), routes.geometry(ride.routeVersionId()),
				CancellationPolicy.of(cancellation.current()),
				repeats.repeatable(passengerId, Set.of(rideId)).contains(rideId),
				reason == null ? BlockPickupOffer.of(blocks.offered(ride)) : null);
	}

	public List<PassengerStop> stops(UUID passengerId, UUID rideId) {
		Ride ride = visible(passengerId, rideId);
		return stops(ride, stopPlaces(ride));
	}

	private Map<JoinableRides.Section, Answer> ask(UUID passengerId, List<Section> sections, int seats) {
		return joinableRides.ask(passengerId, sections.stream().map(OfferedSections::asked).toList(), seats);
	}

	/** From every pickup before this drop-off, in order. */
	private static List<Section> sectionsTo(Ride ride, Point dropoff) {
		return ride.stops()
			.stream()
			.filter(stop -> stop.pickup() && stop.seq() < dropoff.seq())
			.map(stop -> section(ride, stop.placeId(), dropoff.placeId()))
			.toList();
	}

	private static NotBookableReason reason(Answer answer) {
		return answer.yes() ? null : switch (answer.refusal()) {
			case OWN_RIDE -> NotBookableReason.OWN_RIDE;
			case ALREADY_ASKED -> NotBookableReason.ALREADY_ASKED;
			case NOT_AVAILABLE -> NotBookableReason.NOT_AVAILABLE;
			case NOT_REACHABLE -> NotBookableReason.NOT_REACHABLE;
			case FULL -> NotBookableReason.FULL;
		};
	}

	/**
	 * Departures of an ACTIVE route that can be booked, and rides on their way that can be joined, soonest first.
	 *
	 * @param from calendar day in Addis Ababa; {@code null} for today
	 * @param days counted from {@code from}
	 */
	public List<Departure> timeline(UUID passengerId, UUID routeId, LocalDate from, int days) {
		List<UUID> versions = routes.versionsOfActive(routeId);
		if (versions.isEmpty()) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		Instant now = clock.instant();
		LocalDate today = LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA);
		LocalDate first = from == null ? today : from;
		if (first.isAfter(today.plusYears(1)) || first.isBefore(today.minusDays(days))) {
			return List.of();
		}
		Instant start = first.isAfter(today) ? first.atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant() : now;
		List<Section> departures = search.departures(passengerId, versions, start,
				first.plusDays(days).atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant(), MAX_DEPARTURES);
		// Whatever is on its way belongs to today, also when it left before midnight.
		Map<UUID, Joinable> joinable = new HashMap<>();
		if (!first.isAfter(today) && first.plusDays(days).isAfter(today)) {
			joinable.putAll(joinable(passengerId, search.departuresOnTheWay(passengerId, versions, MAX_DEPARTURES)));
			// A ride that started since the first query counts as started.
			departures = Stream
				.concat(joinable.values().stream().map(Joinable::section),
						departures.stream().filter(section -> !joinable.containsKey(section.ride().id())))
				.sorted(Comparator.comparing((Section section) -> section.ride().departureAt())
					.thenComparing(section -> section.ride().id()))
				.toList();
		}
		List<Offered> valid = sections.valid(departures, 1);
		if (valid.isEmpty()) {
			return List.of();
		}
		Map<UUID, StopPlace> stopPlaces = places.findAll(valid.stream()
			.flatMap(offered -> Stream.of(offered.section().pickup().placeId(), offered.section().dropoff().placeId()))
			.collect(Collectors.toSet()));
		Map<UUID, Ratings.Shown> shownRatings = ratings
			.shown(valid.stream().map(offered -> offered.section().ride().driverId()).collect(Collectors.toSet()));
		return valid.stream().map(offered -> {
			Joinable joined = joinable.get(offered.rideId());
			return departure(joined == null ? offered : offered.joinedAs(joined.joining()), stopPlaces, shownRatings);
		}).toList();
	}

	private static Departure departure(Offered offered, Map<UUID, StopPlace> stopPlaces, Map<UUID, Ratings.Shown> shownRatings) {
		Section section = offered.section();
		Offer ride = section.ride();
		return new Departure(ride.id(), ride.departureAt(),
				OfferedSections.stop(section.pickup(), stopPlaces.get(section.pickup().placeId()), null,
						offered.pickupAt()),
				OfferedSections.stop(section.dropoff(), stopPlaces.get(section.dropoff().placeId()), null,
						offered.dropoffAt()),
				OfferedSections.vehicle(offered.vehicle()),
				ResultDriver.of(offered.driverFirstName(), offered.driverPhotoId(), true, shownRatings.get(ride.driverId())), ride.seatsTotal(),
				section.seatsFree(), offered.price().farePerSeat(), ride.departureCommitment(), offered.onTheWay(),
				offered.onTheWay() ? offered.joining().enRoute() : null,
				offered.onTheWay() ? offered.joining().near() : null);
	}

	/** The rides that can be joined at some stop: from the first such stop as far as there is a seat. */
	private Map<UUID, Joinable> joinable(UUID passengerId, List<Section> onTheWay) {
		if (onTheWay.isEmpty()) {
			return Map.of();
		}
		List<Section> choices = rides
			.findAll(onTheWay.stream().map(section -> section.ride().id()).collect(Collectors.toSet()))
			.values()
			.stream()
			.flatMap(ride -> choices(ride).stream())
			.toList();
		Map<JoinableRides.Section, Answer> answers = ask(passengerId, choices, 1);
		Map<UUID, Joinable> joinable = new HashMap<>();
		for (Section section : choices) {
			Answer answer = answers.get(OfferedSections.asked(section));
			if (answer.yes()) {
				joinable.putIfAbsent(section.ride().id(), new Joinable(section, answer.joining()));
			}
		}
		return joinable;
	}

	/** From every pickup, in order, to every later drop-off, the last one first. */
	private static List<Section> choices(Ride ride) {
		List<Section> choices = new ArrayList<>();
		for (Stop pickup : ride.stops()) {
			if (pickup.pickup()) {
				ride.stops()
					.reversed()
					.stream()
					.filter(stop -> stop.dropoff() && stop.seq() > pickup.seq())
					.forEach(dropoff -> choices.add(section(ride, pickup, dropoff)));
			}
		}
		return choices;
	}

	private record Joinable(Section section, Joining joining) {
	}

	private Ride visible(UUID passengerId, UUID rideId) {
		return rides.find(rideId)
			.filter(ride -> VISIBLE.contains(ride.status()) || bookings.hasBooking(rideId, passengerId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private NotBookableReason notBookable(Ride ride, UUID passengerId, boolean available, boolean enoughSeats) {
		if (ride.driverId().equals(passengerId)) {
			return NotBookableReason.OWN_RIDE;
		}
		if (!available) {
			return NotBookableReason.NOT_AVAILABLE;
		}
		if (!ride.bookingCutoffAt().isAfter(clock.instant())) {
			return NotBookableReason.CUTOFF_PASSED;
		}
		return enoughSeats ? null : NotBookableReason.FULL;
	}

	private static Section section(Ride ride, UUID pickupPlaceId, UUID dropoffPlaceId) {
		Stop pickup = ride.stops()
			.stream()
			.filter(Stop::pickup)
			.filter(at(pickupPlaceId))
			.findFirst()
			.orElseThrow(() -> FieldErrors.of("pickupPlaceId", "this ride does not collect there"));
		Stop dropoff = ride.stops()
			.reversed()
			.stream()
			.filter(Stop::dropoff)
			.filter(at(dropoffPlaceId))
			.filter(stop -> stop.seq() > pickup.seq())
			.findFirst()
			.orElseThrow(() -> FieldErrors.of("dropoffPlaceId", "this ride does not drop off there after the pickup"));
		return section(ride, pickup, dropoff);
	}

	private static int seatsFree(Ride ride, int fromSeq, int toSeq) {
		return ride.segments()
			.stream()
			.filter(segment -> segment.seq() >= fromSeq && segment.seq() < toSeq)
			.mapToInt(Segment::seatsFree)
			.min()
			.orElseThrow();
	}

	private static Section section(Ride ride, Stop pickup, Stop dropoff) {
		return new Section(Offer.of(ride),
				new Point(pickup.seq(), pickup.placeId(), pickup.offsetM(), pickup.plannedDepartureAt()),
				new Point(dropoff.seq(), dropoff.placeId(), dropoff.offsetM(), dropoff.plannedArrivalAt()),
				seatsFree(ride, pickup.seq(), dropoff.seq()));
	}

	private static Predicate<Stop> at(UUID placeId) {
		return stop -> placeId == null || stop.placeId().equals(placeId);
	}

	private Map<UUID, StopPlace> stopPlaces(Ride ride) {
		return places.findAll(ride.stops().stream().map(Stop::placeId).toList());
	}

	private static List<PassengerStop> stops(Ride ride, Map<UUID, StopPlace> stopPlaces) {
		Map<Integer, Integer> free = ride.segments()
			.stream()
			.collect(Collectors.toMap(Segment::seq, Segment::seatsFree));
		return ride.stops().stream().map(stop -> {
			StopPlace place = stopPlaces.get(stop.placeId());
			return new PassengerStop(stop.seq(), stop.placeId(), place.nameEn(), place.nameAm(), place.location(),
					place.instructionsEn(), place.instructionsAm(), stop.plannedArrivalAt(), stop.plannedDepartureAt(),
					stop.pickup(), stop.dropoff(), free.get(stop.seq()));
		}).toList();
	}

}
