package com.condoride.api.safety.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import com.condoride.api.booking.application.FollowedTrips;
import com.condoride.api.booking.application.FollowedTrips.Trip;
import com.condoride.api.driver.application.DriverNames;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.crypto.OpaqueTokens;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.LiveViews.LivePosition;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideRuns.StopProgress;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Stop;
import com.condoride.api.safety.application.TripShareViews.SharedHelp;
import com.condoride.api.safety.application.TripShareViews.SharedStop;
import com.condoride.api.safety.application.TripShareViews.SharedTrip;
import com.condoride.api.safety.application.TripShareViews.SharedTripDetails;
import com.condoride.api.safety.application.TripShareViews.SharedVehicle;
import com.condoride.api.safety.application.TripShareViews.State;
import com.condoride.api.safety.infrastructure.IncidentStore;
import com.condoride.api.safety.infrastructure.ShareLinkStore;
import com.condoride.jooq.safety.tables.records.IncidentsRecord;
import com.condoride.jooq.safety.tables.records.TripShareLinksRecord;

import org.springframework.stereotype.Service;

/**
 * What a link shows to anybody who has it, without an account (technical design §15.1): one trip while it lasts, with the
 * vehicle and the driver's first name, and nobody's phone number or surname. Afterwards only how it ended.
 */
@Service
public class SharedTrips {

	/** As {@link OpaqueTokens#create} makes them; anything else is not worth a query. */
	private static final String TOKEN = "[A-Za-z0-9_-]{43}";

	private final ShareLinkStore links;

	private final IncidentStore incidents;

	private final FollowedTrips trips;

	private final Rides rides;

	private final RideRuns runs;

	private final RouteCatalog routes;

	private final PlaceService places;

	private final Vehicles vehicles;

	private final DriverNames drivers;

	private final AccountDirectory accounts;

	private final RateLimiter limiter;

	private final FieldCipher cipher;

	private final SafetyProperties properties;

	private final Clock clock;

	SharedTrips(ShareLinkStore links, IncidentStore incidents, FollowedTrips trips, Rides rides, RideRuns runs,
			RouteCatalog routes, PlaceService places, Vehicles vehicles, DriverNames drivers, AccountDirectory accounts,
			RateLimiter limiter, FieldCipher cipher, SafetyProperties properties, Clock clock) {
		this.links = links;
		this.incidents = incidents;
		this.trips = trips;
		this.rides = rides;
		this.runs = runs;
		this.routes = routes;
		this.places = places;
		this.vehicles = vehicles;
		this.drivers = drivers;
		this.accounts = accounts;
		this.limiter = limiter;
		this.cipher = cipher;
		this.properties = properties;
		this.clock = clock;
	}

	/** {@code NOT_FOUND} alike for a link that never was, has expired or was ended. */
	public SharedTrip open(String token, String clientAddress) {
		String address = cipher.keyedHash(RateLimiter.ipBucket(clientAddress), "safety.trip-share.address");
		limiter.hit("trip-share:" + address, properties.viewsPerAddress());
		Instant now = clock.instant();
		if (!token.matches(TOKEN)) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		TripShareLinksRecord link = links.active(OpaqueTokens.sha256(token), now)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		// Closing the call for help ends its links, so this one is open.
		IncidentsRecord incident = link.getIncidentId() == null ? null
				: incidents.find(link.getIncidentId()).orElseThrow();
		Ride ride = rides.find(link.getRideId()).orElseThrow();
		Trip trip = link.getBookingId() == null ? null : trips.find(link.getBookingId()).orElseThrow();
		State state = trip == null ? state(ride) : state(trip);
		boolean over = state == State.ARRIVED || state == State.ENDED;
		return new SharedTrip(state, name(link.getCreatedBy()), trip == null,
				state == State.ARRIVED && trip != null ? trip.droppedOffAt() : null,
				over && incident == null ? null : details(ride, trip, over), incident == null ? null : help(incident), now);
	}

	private String name(UUID userId) {
		return Objects.requireNonNullElse(accounts.contacts(Set.of(userId)).get(userId).firstName(), "");
	}

	private SharedTripDetails details(Ride ride, Trip trip, boolean over) {
		Stop first = trip == null ? ride.stops().getFirst() : stop(ride, trip.pickupSeq());
		Stop last = trip == null ? ride.stops().getLast() : stop(ride, trip.dropoffSeq());
		Map<UUID, PlaceView> byPlace = places.findAll(Set.of(first.placeId(), last.placeId()));
		Progress progress = runs.progress(List.of(ride.id())).get(ride.id());
		var route = routes.findAll(Set.of(ride.routeVersionId())).get(ride.routeVersionId()).route();
		VehicleView vehicle = vehicles.find(ride.vehicleId()).orElseThrow();
		// Nobody follows the vehicle after the person has left it.
		LivePosition position = over || progress == null || progress.status() != RideStatus.IN_PROGRESS ? null
				: LivePosition.of(progress.position());
		return new SharedTripDetails(Objects.requireNonNullElse(drivers.firstNames(Set.of(ride.driverId())).get(ride.driverId()), ""),
				new SharedVehicle(vehicle.make(), vehicle.model(), vehicle.colourEn(), vehicle.colourAm(),
						vehicle.plateCode() + " " + vehicle.plateRegion() + " " + vehicle.plateNumber()),
				route.nameEn(), route.nameAm(), stop(first, trip == null ? first.plannedDepartureAt() : trip.pickupAt(), byPlace, progress),
				stop(last, trip == null ? last.plannedArrivalAt() : trip.dropoffAt(), byPlace, progress), position);
	}

	private static Stop stop(Ride ride, int seq) {
		return ride.stops().stream().filter(stop -> stop.seq() == seq).findFirst().orElseThrow();
	}

	private static SharedStop stop(Stop stop, Instant plannedAt, Map<UUID, PlaceView> places, Progress progress) {
		PlaceView place = places.get(stop.placeId());
		StopProgress live = progress == null ? null
				: progress.stops().stream().filter(other -> other.seq() == stop.seq()).findFirst().orElse(null);
		Instant expected = live == null ? null
				: Stream.of(live.arrivedAt(), live.departedAt(), live.eta()).filter(Objects::nonNull).findFirst().orElse(null);
		return new SharedStop(place.nameEn(), place.nameAm(), place.location(), plannedAt, expected);
	}

	private static SharedHelp help(IncidentsRecord incident) {
		return new SharedHelp(incident.getCreatedAt(), incident.getSafeAt(),
				incident.getLocation() == null ? null : LatLng.of(incident.getLocation()), incident.getLocationAt());
	}

	private static State state(Trip trip) {
		return switch (trip.status()) {
			case HELD, PENDING_DRIVER_APPROVAL, CONFIRMED -> State.WAITING;
			case BOARDED -> State.ON_BOARD;
			case COMPLETED -> State.ARRIVED;
			case NO_SHOW, CANCELLED, EXPIRED, REJECTED -> State.ENDED;
		};
	}

	private static State state(Ride ride) {
		return switch (ride.status()) {
			case DRAFT, PUBLISHED, READY_TO_DEPART -> State.WAITING;
			case IN_PROGRESS -> State.ON_BOARD;
			case COMPLETED -> State.ARRIVED;
			case CANCELLED, NOT_OPERATED -> State.ENDED;
		};
	}

}
