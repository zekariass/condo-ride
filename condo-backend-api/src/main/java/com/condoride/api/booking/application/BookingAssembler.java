package com.condoride.api.booking.application;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.application.BookingViews.Boarding;
import com.condoride.api.booking.application.BookingViews.Booking;
import com.condoride.api.booking.application.BookingViews.BookingDriver;
import com.condoride.api.booking.application.BookingViews.BookingFare;
import com.condoride.api.booking.application.BookingViews.BookingRide;
import com.condoride.api.booking.application.BookingViews.BookingStop;
import com.condoride.api.booking.application.BookingViews.BookingVehicle;
import com.condoride.api.driver.application.DriverNames;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideViews.RideRoute;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Component;

/** Builds what the passenger sees from the stored bookings and the modules that own the rest. */
@Component
class BookingAssembler {

	private final Rides rides;

	private final RouteCatalog routes;

	private final PlaceService places;

	private final Vehicles vehicles;

	private final DriverNames driverNames;

	private final BoardingCodes boarding;

	private final BookingProperties properties;

	BookingAssembler(Rides rides, RouteCatalog routes, PlaceService places, Vehicles vehicles,
			DriverNames driverNames, BoardingCodes boarding, BookingProperties properties) {
		this.rides = rides;
		this.routes = routes;
		this.places = places;
		this.vehicles = vehicles;
		this.driverNames = driverNames;
		this.boarding = boarding;
		this.properties = properties;
	}

	Booking booking(BookingsRecord booking) {
		return bookings(List.of(booking)).getFirst();
	}

	/** Same order. */
	List<Booking> bookings(List<BookingsRecord> bookings) {
		if (bookings.isEmpty()) {
			return List.of();
		}
		Map<UUID, Ride> byRide = rides.findAll(ids(bookings.stream().map(BookingsRecord::getRideId)));
		Map<UUID, RouteVersion> versions = routes.findAll(ids(byRide.values().stream().map(Ride::routeVersionId)));
		Map<UUID, String> drivers = driverNames.firstNames(ids(byRide.values().stream().map(Ride::driverId)));
		Map<UUID, PlaceView> byPlace = places.findAll(ids(
				bookings.stream().flatMap(booking -> Stream.of(booking.getPickupPlaceId(), booking.getDropoffPlaceId()))));
		Map<UUID, BookingVehicle> byVehicle = new HashMap<>();
		ids(byRide.values().stream().map(Ride::vehicleId))
			.forEach(id -> byVehicle.put(id, vehicle(vehicles.find(id).orElseThrow())));
		return bookings.stream().map(booking -> {
			Ride ride = byRide.get(booking.getRideId());
			BookingRide rideView = new BookingRide(ride.id(), ride.status(),
					route(versions.get(ride.routeVersionId()).route()), ride.departureAt(),
					byVehicle.get(ride.vehicleId()), new BookingDriver(drivers.get(ride.driverId())));
			return booking(booking, ride, rideView, byPlace);
		}).toList();
	}

	private Booking booking(BookingsRecord booking, Ride ride, BookingRide rideView, Map<UUID, PlaceView> places) {
		Function<Long, Money> money = minor -> new Money(minor, booking.getCurrency());
		return new Booking(booking.getId(), booking.getCode(), BookingStatus.valueOf(booking.getStatus()), rideView,
				stop(booking.getPickupSeq(), places.get(booking.getPickupPlaceId()), booking.getPickupAt()),
				stop(booking.getDropoffSeq(), places.get(booking.getDropoffPlaceId()), booking.getDropoffAt()),
				booking.getSeats(),
				new BookingFare(money.apply(booking.getFarePerSeatMinor()), money.apply(booking.getFareTotalMinor()),
						money.apply(booking.getPlatformDiscountMinor()), money.apply(booking.getTaxMinor()),
						money.apply(booking.getPassengerPayableMinor())),
				PaymentMethod.valueOf(booking.getPaymentMethod()), PaymentStatus.valueOf(booking.getPaymentStatus()),
				CashCollectionStatus.valueOf(booking.getCashCollectionStatus()),
				ParticipationType.valueOf(booking.getParticipationType()), boarding(booking, ride),
				Bookings.cancellable(booking, ride), booking.getCreatedAt(), booking.getCancelledAt(),
				booking.getCancelledByType() == null ? null : CancelledBy.valueOf(booking.getCancelledByType()),
				booking.getCancelReason());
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

	private static RideRoute route(Route route) {
		return new RideRoute(route.id(), route.code(), route.nameEn(), route.nameAm(), route.directionType());
	}

	private static BookingVehicle vehicle(VehicleView vehicle) {
		return new BookingVehicle(vehicle.categoryCode(), vehicle.make(), vehicle.model(), vehicle.colourEn(),
				vehicle.colourAm(),
				vehicle.plateCode() + " " + vehicle.plateRegion() + " " + vehicle.plateNumber());
	}

	private static Set<UUID> ids(Stream<UUID> ids) {
		return ids.collect(Collectors.toSet());
	}

}
