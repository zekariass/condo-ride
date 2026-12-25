package com.condoride.api.demand.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.CancellationTerms;
import com.condoride.api.booking.application.RideBookings;
import com.condoride.api.demand.application.DiscoveryViews.CancellationPolicy;
import com.condoride.api.demand.application.DiscoveryViews.Departure;
import com.condoride.api.demand.application.DiscoveryViews.NotBookableReason;
import com.condoride.api.demand.application.DiscoveryViews.PassengerStop;
import com.condoride.api.demand.application.DiscoveryViews.ResultDriver;
import com.condoride.api.demand.application.DiscoveryViews.ResultRoute;
import com.condoride.api.demand.application.DiscoveryViews.RideDetails;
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
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Segment;
import com.condoride.api.ride.application.Rides.Stop;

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

	private final OfferedSections sections;

	private final PublishEligibility eligibility;

	private final Vehicles vehicles;

	private final RouteCatalog routes;

	private final PlaceCatalog places;

	private final Fares fares;

	private final CancellationTerms cancellation;

	private final Clock clock;

	RideReads(Rides rides, RideSearch search, RideBookings bookings, OfferedSections sections,
			PublishEligibility eligibility, Vehicles vehicles, RouteCatalog routes, PlaceCatalog places, Fares fares,
			CancellationTerms cancellation, Clock clock) {
		this.rides = rides;
		this.search = search;
		this.bookings = bookings;
		this.sections = sections;
		this.eligibility = eligibility;
		this.vehicles = vehicles;
		this.routes = routes;
		this.places = places;
		this.fares = fares;
		this.cancellation = cancellation;
		this.clock = clock;
	}

	/**
	 * @param pickupPlaceId {@code null} for the first pickup
	 * @param dropoffPlaceId {@code null} for the last drop-off
	 */
	public RideDetails details(UUID passengerId, UUID rideId, UUID pickupPlaceId, UUID dropoffPlaceId, int seats) {
		Ride ride = visible(passengerId, rideId);
		Section section = section(ride, pickupPlaceId, dropoffPlaceId);
		Offer offer = section.ride();
		Route route = routes.find(ride.routeVersionId()).orElseThrow().route();
		Price price = fares.price(OfferedSections.priced(section, route), seats);
		Trip trip = OfferedSections.trip(offer);
		Standing standing = eligibility.checkAll(List.of(trip)).get(trip);
		Blocker blocker = standing.eligibility().blocker();
		boolean open = RideStatus.NOT_STARTED.contains(ride.status());
		NotBookableReason reason = notBookable(ride, passengerId, open && blocker == null && route.active(),
				section.seatsFree() >= seats);
		Map<UUID, StopPlace> stopPlaces = stopPlaces(ride);
		return new RideDetails("PUBLISHED_RIDE", rideId, ResultRoute.of(route),
				OfferedSections.stop(section.pickup(), stopPlaces.get(section.pickup().placeId()), null),
				OfferedSections.stop(section.dropoff(), stopPlaces.get(section.dropoff().placeId()), null),
				OfferedSections.vehicle(vehicles.find(ride.vehicleId()).orElseThrow()),
				new ResultDriver(standing.driverFirstName(), blocker != Blocker.DRIVER_NOT_APPROVED, null),
				section.seatsFree(), price.farePerSeat(), price.total(), OfferedSections.paymentMethods(offer),
				ride.departureCommitment(),
				OfferedSections.conditional(offer, bookings.confirmed(List.of(rideId)).get(rideId)),
				open ? sections.tabs(offer, section.seatsFree() >= seats) : List.of(), List.of(), ride.status(),
				reason == null, reason, ride.bookingCutoffAt(), stops(ride, stopPlaces),
				routes.geometry(ride.routeVersionId()),
				CancellationPolicy.of(cancellation.current()));
	}

	public List<PassengerStop> stops(UUID passengerId, UUID rideId) {
		Ride ride = visible(passengerId, rideId);
		return stops(ride, stopPlaces(ride));
	}

	/**
	 * Departures of an ACTIVE route that can be booked, soonest first.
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
		return sections.valid(departures, 1)
			.stream()
			.map(offered -> new Departure(offered.rideId(), offered.section().ride().departureAt(),
					offered.section().ride().vehicleCategoryCode(), offered.section().seatsFree(),
					offered.price().farePerSeat(), offered.section().ride().departureCommitment()))
			.toList();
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
		int free = ride.segments()
			.stream()
			.filter(segment -> segment.seq() >= pickup.seq() && segment.seq() < dropoff.seq())
			.mapToInt(Segment::seatsFree)
			.min()
			.orElseThrow();
		return new Section(Offer.of(ride),
				new Point(pickup.seq(), pickup.placeId(), pickup.offsetM(), pickup.plannedDepartureAt()),
				new Point(dropoff.seq(), dropoff.placeId(), dropoff.offsetM(), dropoff.plannedArrivalAt()), free);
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
