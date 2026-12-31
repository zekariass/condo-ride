package com.condoride.api.booking.application;

import java.time.Clock;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.BookingTypes.CashCollectionStatus;
import com.condoride.api.booking.application.BookingTypes.ParticipationType;
import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.DriverRunViews.Manifest;
import com.condoride.api.booking.application.DriverRunViews.ManifestPassenger;
import com.condoride.api.booking.application.DriverRunViews.ManifestStop;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.identity.application.AccountDirectory;
import com.condoride.api.identity.application.AccountDirectory.Contact;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.ride.application.Rides.Stop;
import com.condoride.jooq.booking.tables.records.BookingsRecord;

import org.springframework.stereotype.Service;

/**
 * Who gets on and off where, with what the driver's phone needs to check them without a connection (product
 * requirements §13.6).
 */
@Service
public class Manifests {

	private static final Set<BookingStatus> LISTED = Set.copyOf(EnumSet.of(BookingStatus.CONFIRMED,
			BookingStatus.BOARDED, BookingStatus.COMPLETED, BookingStatus.NO_SHOW));

	private final Rides rides;

	private final BookingStore bookings;

	private final PlaceService places;

	private final AccountDirectory accounts;

	private final BoardingCodes codes;

	private final Clock clock;

	Manifests(Rides rides, BookingStore bookings, PlaceService places, AccountDirectory accounts, BoardingCodes codes,
			Clock clock) {
		this.rides = rides;
		this.bookings = bookings;
		this.places = places;
		this.accounts = accounts;
		this.codes = codes;
		this.clock = clock;
	}

	public Manifest manifest(UUID driverId, UUID rideId) {
		Ride ride = DriversRide.of(rides.find(rideId), driverId);
		List<BookingsRecord> listed = bookings.onRide(rideId, LISTED);
		Map<UUID, PlaceView> byPlace = places
			.findAll(ride.stops().stream().map(Stop::placeId).collect(Collectors.toSet()));
		Map<UUID, Contact> contacts = accounts
			.contacts(listed.stream().map(BookingsRecord::getBookerUserId).collect(Collectors.toSet()));
		return new Manifest(rideId, ride.status(), clock.instant(), codes.rawPublicKey(),
				ride.stops().stream().map(stop -> stop(stop, byPlace.get(stop.placeId()))).toList(),
				listed.stream().map(booking -> passenger(booking, contacts.get(booking.getBookerUserId()))).toList());
	}

	/** Where people get on, the time they were told; otherwise the arrival. */
	private static ManifestStop stop(Stop stop, PlaceView place) {
		return new ManifestStop(stop.seq(), stop.placeId(), place.nameEn(), place.nameAm(),
				stop.pickup() ? stop.plannedDepartureAt() : stop.plannedArrivalAt(), stop.pickup(), stop.dropoff());
	}

	/** Afterwards the driver no longer needs to know where somebody lives. */
	private static boolean expected(BookingsRecord booking) {
		return BookingStatus.CONFIRMED.name().equals(booking.getStatus())
				|| BookingStatus.BOARDED.name().equals(booking.getStatus());
	}

	private ManifestPassenger passenger(BookingsRecord booking, Contact contact) {
		return new ManifestPassenger(booking.getId(), booking.getCode(), contact == null ? null : contact.firstName(),
				booking.getSeats(), BookingStatus.valueOf(booking.getStatus()),
				ParticipationType.valueOf(booking.getParticipationType()), booking.getPickupSeq(),
				booking.getDropoffSeq(), booking.getPickupAt(), expected(booking) ? BookingAssembler.block(booking) : null,
				new Money(booking.getPickupSurchargeMinor(), booking.getCurrency()),
				new Money(booking.getPassengerPayableMinor(), booking.getCurrency()),
				PaymentMethod.valueOf(booking.getPaymentMethod()),
				CashCollectionStatus.valueOf(booking.getCashCollectionStatus()),
				codes.pinCheck(booking.getId(), booking.getBoardingPinEnc()), booking.getBoardedAt(),
				booking.getDroppedOffAt());
	}

}
