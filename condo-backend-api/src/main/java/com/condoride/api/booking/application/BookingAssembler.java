package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BookingCommands.BlockPickup;
import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.application.BookingViews.Boarding;
import com.condoride.api.booking.application.BookingViews.Booking;
import com.condoride.api.booking.application.BookingViews.BookingDriver;
import com.condoride.api.booking.application.BookingViews.BookingFare;
import com.condoride.api.booking.application.BookingViews.BookingRefund;
import com.condoride.api.booking.application.BookingViews.BookingRide;
import com.condoride.api.booking.application.BookingViews.BookingStop;
import com.condoride.api.booking.application.BookingViews.BookingVehicle;
import com.condoride.api.booking.application.BookingViews.EnRoute;
import com.condoride.api.booking.application.BookingViews.GivenRating;
import com.condoride.api.driver.application.DriverNames;
import com.condoride.api.driver.application.DriverPhotos;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.payment.application.Refunds.Refund;
import com.condoride.api.payment.application.Refunds;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideRuns;
import com.condoride.api.ride.application.RideRuns.Progress;
import com.condoride.api.ride.application.RideViews.RideRoute;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Component;

/** Builds what the passenger sees from the stored bookings and the modules that own the rest. */
@Component
class BookingAssembler {

	private final Rides rides;

	private final RideRuns runs;

	private final RouteCatalog routes;

	private final PlaceService places;

	private final Vehicles vehicles;

	private final DriverNames driverNames;

	private final DriverPhotos driverPhotos;

	private final BoardingCodes boarding;

	private final BookingProperties properties;

	private final CompletedTrips trips;

	private final GivenRatings ratings;

	private final RepeatableRides repeats;

	private final Refunds refunds;

	private final Clock clock;

	BookingAssembler(Rides rides, RideRuns runs, RouteCatalog routes, PlaceService places, Vehicles vehicles,
			DriverNames driverNames, DriverPhotos driverPhotos, BoardingCodes boarding, BookingProperties properties, CompletedTrips trips,
			GivenRatings ratings, RepeatableRides repeats, Refunds refunds, Clock clock) {
		this.refunds = refunds;
		this.trips = trips;
		this.ratings = ratings;
		this.repeats = repeats;
		this.rides = rides;
		this.runs = runs;
		this.clock = clock;
		this.routes = routes;
		this.places = places;
		this.vehicles = vehicles;
		this.driverNames = driverNames;
		this.driverPhotos = driverPhotos;
		this.boarding = boarding;
		this.properties = properties;
	}

	Booking booking(BookingsRecord booking) {
		return bookings(List.of(booking)).getFirst();
	}

	/** For a caller that has the ride locked: progress must not be read then (see {@link Bookability#check}). */
	Booking booking(BookingsRecord booking, Map<UUID, Progress> progress) {
		return bookings(List.of(booking), progress).getFirst();
	}

	/** All of the same passenger. Same order. */
	List<Booking> bookings(List<BookingsRecord> bookings) {
		Set<UUID> coming = ids(
				bookings.stream().filter(BookingAssembler::waitsForVehicle).map(BookingsRecord::getRideId));
		return bookings(bookings, coming.isEmpty() ? Map.of() : runs.progress(coming));
	}

	private List<Booking> bookings(List<BookingsRecord> bookings, Map<UUID, Progress> progress) {
		if (bookings.isEmpty()) {
			return List.of();
		}
		Map<UUID, Ride> byRide = rides.findAll(ids(bookings.stream().map(BookingsRecord::getRideId)));
		Map<UUID, RouteVersion> versions = routes.findAll(ids(byRide.values().stream().map(Ride::routeVersionId)));
		Set<UUID> driverIds = ids(byRide.values().stream().map(Ride::driverId));
		Map<UUID, String> drivers = driverNames.firstNames(driverIds);
		Map<UUID, UUID> pictures = driverPhotos.shown(driverIds);
		Map<UUID, PlaceView> byPlace = places.findAll(ids(
				bookings.stream().flatMap(booking -> Stream.of(booking.getPickupPlaceId(), booking.getDropoffPlaceId()))));
		Map<UUID, BookingVehicle> byVehicle = new HashMap<>();
		ids(byRide.values().stream().map(Ride::vehicleId))
			.forEach(id -> byVehicle.put(id, vehicle(vehicles.find(id).orElseThrow())));
		Set<UUID> completed = ids(bookings.stream()
			.filter(booking -> BookingStatus.COMPLETED.name().equals(booking.getStatus()))
			.map(BookingsRecord::getId));
		Map<UUID, Integer> stars = completed.isEmpty() ? Map.of() : ratings.stars(completed);
		Set<UUID> repeatable = repeats.repeatable(bookings.getFirst().getBookerUserId(), byRide.keySet());
		Map<UUID, Refund> returned = refunds.of(ids(bookings.stream()
			.filter(booking -> PaymentMethod.GATEWAY.name().equals(booking.getPaymentMethod()))
			.map(BookingsRecord::getId)));
		return bookings.stream().map(booking -> {
			Ride ride = byRide.get(booking.getRideId());
			// Asking must not be a way to collect plates: search shows only the outline.
			BookingVehicle vehicle = byVehicle.get(ride.vehicleId());
			BookingRide rideView = new BookingRide(ride.id(), ride.status(),
					route(versions.get(ride.routeVersionId()).route()), ride.departureAt(),
					booking.getConfirmedAt() == null ? vehicle.withoutPlate() : vehicle, new BookingDriver(drivers.get(ride.driverId()), pictures.get(ride.driverId())));
			return booking(booking, ride, rideView, byPlace, progress.get(ride.id()), stars.get(booking.getId()),
					repeatable.contains(ride.id()), returned.get(booking.getId()));
		}).toList();
	}

	private Booking booking(BookingsRecord booking, Ride ride, BookingRide rideView, Map<UUID, PlaceView> places,
			Progress progress, Integer stars, boolean repeatable, Refund refund) {
		Function<Long, Money> money = minor -> new Money(minor, booking.getCurrency());
		return new Booking(booking.getId(), booking.getCode(), BookingStatus.valueOf(booking.getStatus()), rideView,
				stop(booking.getPickupSeq(), places.get(booking.getPickupPlaceId()), booking.getPickupAt()),
				stop(booking.getDropoffSeq(), places.get(booking.getDropoffPlaceId()), booking.getDropoffAt()),
				booking.getSeats(),
				new BookingFare(money.apply(booking.getFarePerSeatMinor()), money.apply(booking.getFareTotalMinor()),
						money.apply(booking.getPlatformDiscountMinor()), money.apply(booking.getTaxMinor()),
						money.apply(booking.getPickupSurchargeMinor()),
						money.apply(booking.getPassengerPayableMinor())),
				PaymentMethod.valueOf(booking.getPaymentMethod()), PaymentStatus.valueOf(booking.getPaymentStatus()),
				CashCollectionStatus.valueOf(booking.getCashCollectionStatus()),
				ParticipationType.valueOf(booking.getParticipationType()), boarding(booking, ride),
				Bookings.cancellable(booking, ride), booking.getCreatedAt(), booking.getCancelledAt(),
				booking.getCancelledByType() == null ? null : CancelledBy.valueOf(booking.getCancelledByType()),
				booking.getCancelReason(), booking.getBoardedAt(), booking.getDroppedOffAt(),
				BookingStatus.PENDING_DRIVER_APPROVAL.name().equals(booking.getStatus())
						? booking.getDriverResponseExpiresAt() : null,
				BookingStatus.HELD.name().equals(booking.getStatus()) ? booking.getHoldExpiresAt() : null,
				refund == null ? null : new BookingRefund(refund.amount(), refund.sent()),
				waitsForVehicle(booking) && progress != null ? enRoute(booking, progress) : null,
				stars == null ? null : new GivenRating(stars), stars == null && trips.ratable(booking),
				repeatable, booking.getRecurringSeatBookingId(),
				booking.getWalkMinutes() == null ? null : booking.getWalkMinutes().intValue(), block(booking));
	}

	static BlockPickup block(BookingsRecord booking) {
		return booking.getBlockLabel() == null ? null
				: new BlockPickup(booking.getBlockLabel(), LatLng.of(booking.getBlockLocation()));
	}

	/** Asked to join a ride on its way, and has not got on yet. */
	private static boolean waitsForVehicle(BookingsRecord booking) {
		return ParticipationType.EN_ROUTE.name().equals(booking.getParticipationType())
				&& (BookingStatus.UNCONFIRMED.contains(BookingStatus.valueOf(booking.getStatus()))
						|| BookingStatus.CONFIRMED.name().equals(booking.getStatus()));
	}

	private EnRoute enRoute(BookingsRecord booking, Progress progress) {
		int seq = booking.getPickupSeq();
		Instant at = Approach.stop(progress, seq)
			.map(stop -> Approach.at(stop, booking.getPickupAt()))
			.orElse(booking.getPickupAt());
		return EnRoute.of(progress, seq, at, clock.instant());
	}

	private Boarding boarding(BookingsRecord booking, Ride ride) {
		if (!BookingStatus.CONFIRMED.name().equals(booking.getStatus())) {
			return null;
		}
		return new Boarding(boarding.pin(booking.getId(), booking.getBoardingPinEnc()),
				boarding.qrPayload(booking.getId(), ride.id(), booking.getSeats(),
						ride.arrivalAt().plus(properties.boardingCodeGrace())));
	}

	private static BookingStop stop(int seq, PlaceView place, Instant at) {
		return new BookingStop(seq, place.id(), place.nameEn(), place.nameAm(), place.location(),
				place.instructionsEn(), place.instructionsAm(), at);
	}

	static RideRoute route(Route route) {
		return new RideRoute(route.id(), route.code(), route.nameEn(), route.nameAm(), route.directionType());
	}

	static BookingVehicle vehicle(VehicleView vehicle) {
		return new BookingVehicle(vehicle.categoryCode(), vehicle.make(), vehicle.model(), vehicle.colourEn(),
				vehicle.colourAm(),
				vehicle.plateCode() + " " + vehicle.plateRegion() + " " + vehicle.plateNumber());
	}

	private static Set<UUID> ids(Stream<UUID> ids) {
		return ids.collect(Collectors.toSet());
	}

}
