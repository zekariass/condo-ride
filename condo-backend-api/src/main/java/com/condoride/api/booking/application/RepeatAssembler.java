package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingViews.BookingDriver;
import com.condoride.api.booking.application.RepeatOffers.Offer;
import com.condoride.api.booking.application.RepeatOffers.Wish;
import com.condoride.api.booking.application.RepeatTypes.DayState;
import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.booking.application.RepeatViews.Day;
import com.condoride.api.booking.application.RepeatViews.Preview;
import com.condoride.api.booking.application.RepeatViews.Proposal;
import com.condoride.api.booking.application.RepeatViews.RecurringSeatBooking;
import com.condoride.api.booking.application.RepeatViews.RepeatStop;
import com.condoride.api.booking.infrastructure.RepeatStore;
import com.condoride.api.driver.application.DriverNames;
import com.condoride.api.driver.application.DriverPhotos;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.PlaceView;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.geo.application.RouteCatalog.RouteVersion;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideSchedules;
import com.condoride.api.ride.application.RideSchedules.Schedule;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;

import org.springframework.stereotype.Component;

/** Builds what the passenger sees of a repeating booking. Without locks. */
@Component
class RepeatAssembler {

	private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");

	private final RepeatOffers offers;

	private final RepeatStore repeats;

	private final RideSchedules schedules;

	private final RouteCatalog routes;

	private final PlaceService places;

	private final Vehicles vehicles;

	private final DriverNames driverNames;

	private final DriverPhotos driverPhotos;

	private final CancellationTerms cancellation;

	private final Clock clock;

	RepeatAssembler(RepeatOffers offers, RepeatStore repeats, RideSchedules schedules, RouteCatalog routes,
			PlaceService places, Vehicles vehicles, DriverNames driverNames, DriverPhotos driverPhotos, CancellationTerms cancellation, Clock clock) {
		this.offers = offers;
		this.repeats = repeats;
		this.schedules = schedules;
		this.routes = routes;
		this.places = places;
		this.vehicles = vehicles;
		this.driverNames = driverNames;
		this.driverPhotos = driverPhotos;
		this.cancellation = cancellation;
		this.clock = clock;
	}

	/** @param offered of every day of the schedule, for {@code wish} */
	Preview preview(Wish wish, int daysOfWeek, Money payablePerDay, List<Offer> offered, Instant now) {
		Schedule schedule = wish.schedule();
		RouteVersion version = version(schedule);
		Map<UUID, PlaceView> stops = stops(wish.pickupPlaceId(), wish.dropoffPlaceId());
		// Like a search result: the plate is for those who have booked.
		return new Preview(schedule.id(), schedule.daysOfWeek(), daysOfWeek, HH_MM.format(schedule.departureTime()),
				schedule.validUntil(), BookingAssembler.route(version.route()),
				stop(stops.get(wish.pickupPlaceId()), time(version, wish.pickupPlaceId(), schedule.departureTime())),
				stop(stops.get(wish.dropoffPlaceId()), time(version, wish.dropoffPlaceId(), schedule.departureTime())),
				BookingAssembler.vehicle(vehicles.find(schedule.vehicleId()).orElseThrow()).withoutPlate(),
				driver(schedule), wish.seats(), payablePerDay,
				offered.stream().map(offer -> day(offer, null, now)).toList());
	}

	RecurringSeatBooking view(RecurringSeatBookingsRecord repeat) {
		Instant now = clock.instant();
		Schedule schedule = schedules.find(repeat.getScheduleId()).orElseThrow();
		RouteVersion version = version(schedule);
		LocalTime agreed = repeat.getAgreedDepartureTime();
		UUID pickup = repeat.getPickupPlaceId();
		UUID dropoff = repeat.getDropoffPlaceId();
		Map<UUID, PlaceView> stops = stops(pickup, dropoff);
		RepeatStatus status = RepeatStatus.valueOf(repeat.getStatus());
		boolean active = status == RepeatStatus.ACTIVE;
		// What it would be now interests somebody who has paused it; its days are only read for their bookings then.
		List<Offer> offered = offers.of(wish(repeat, schedule, active ? agreed : schedule.departureTime(), now), now);
		List<Day> days = offered.stream()
			.filter(offer -> shown(repeat, status, offer))
			.map(offer -> day(offer, repeat.getId(), now))
			.toList();
		var vehicle = BookingAssembler.vehicle(vehicles.find(schedule.vehicleId()).orElseThrow());
		boolean booked = days.stream().anyMatch(day -> day.state() == DayState.BOOKED);
		return new RecurringSeatBooking(repeat.getId(), status,
				repeat.getPauseReason() == null ? null : PauseReason.valueOf(repeat.getPauseReason()),
				repeat.getEndReason() == null ? null : EndReason.valueOf(repeat.getEndReason()), schedule.id(),
				schedule.daysOfWeek(), repeat.getDaysOfWeek(), HH_MM.format(agreed), repeat.getValidFrom(),
				repeat.getValidUntil(), schedule.validUntil(), BookingAssembler.route(version.route()),
				stop(stops.get(pickup), time(version, pickup, agreed)),
				stop(stops.get(dropoff), time(version, dropoff, agreed)), booked ? vehicle : vehicle.withoutPlate(),
				driver(schedule), repeat.getSeats(), PaymentMethod.valueOf(repeat.getPaymentMethod()), agreedPayable(repeat),
				status == RepeatStatus.PAUSED && schedule.status() != ScheduleStatus.ENDED
						? proposal(repeat, schedule, version, offered) : null,
				days, repeat.getCreatedAt(), repeat.getVersion());
	}

	Wish wish(RecurringSeatBookingsRecord repeat, Schedule schedule, LocalTime departureTime, Instant now) {
		return new Wish(repeat.getPassengerUserId(), schedule, departureTime, repeat.getPickupPlaceId(),
				repeat.getDropoffPlaceId(), repeat.getSeats(), repeats.days(repeat.getId(), RepeatedDays.today(now)));
	}

	static Money agreedPayable(RecurringSeatBookingsRecord repeat) {
		return new Money(repeat.getAgreedPayableMinor(), repeat.getCurrency());
	}

	/** Of the chosen days that can still be booked. */
	static Optional<Money> highest(List<Offer> offers) {
		return offers.stream().filter(Offer::open).map(Offer::price).max(Comparator.comparingLong(Money::amountMinor));
	}

	private static boolean shown(RecurringSeatBookingsRecord repeat, RepeatStatus status, Offer offer) {
		boolean booked = offer.state() == DayState.BOOKED;
		boolean own = booked && repeat.getId().equals(offer.booking().getRecurringSeatBookingId());
		return switch (status) {
			case ACTIVE -> own || RepeatRules.covers(repeat, offer.day());
			case PAUSED -> own || booked && RepeatRules.covers(repeat, offer.day());
			// Others may belong to a new one on the same schedule.
			case ENDED -> own;
		};
	}

	/** Also after a pause for another reason, if resuming would need a new agreement. */
	private static Proposal proposal(RecurringSeatBookingsRecord repeat, Schedule schedule, RouteVersion version,
			List<Offer> offered) {
		Money agreed = agreedPayable(repeat);
		List<Offer> chosen = offered.stream().filter(offer -> RepeatRules.covers(repeat, offer.day())).toList();
		Money payable = highest(chosen)
			.or(() -> offered.stream().map(Offer::price).filter(price -> price != null).findFirst())
			.orElse(agreed);
		boolean asked = RepeatRules.paused(repeat, PauseReason.TIME_CHANGED)
				|| RepeatRules.paused(repeat, PauseReason.FARE_CHANGED);
		if (!asked && schedule.departureTime().equals(repeat.getAgreedDepartureTime()) && !dearer(payable, agreed)) {
			return null;
		}
		return new Proposal(HH_MM.format(schedule.departureTime()),
				time(version, repeat.getPickupPlaceId(), schedule.departureTime()),
				time(version, repeat.getDropoffPlaceId(), schedule.departureTime()), payable);
	}

	static boolean dearer(Money price, Money agreed) {
		return !price.currency().equals(agreed.currency()) || price.amountMinor() > agreed.amountMinor();
	}

	private Day day(Offer offer, UUID repeatId, Instant now) {
		BookingsRecord booking = offer.booking();
		if (booking == null) {
			return new Day(offer.day(), offer.ride().id(), null, null, null, null, offer.state(), offer.reason(),
					offer.price());
		}
		boolean own = repeatId != null && repeatId.equals(booking.getRecurringSeatBookingId());
		boolean free = own && Bookings.cancellable(booking, offer.ride())
				&& cancellation.free(booking, offer.ride().departureAt(), now);
		return new Day(offer.day(), offer.ride().id(), booking.getId(), booking.getCode(), free, own ? null : true,
				offer.state(), null, new Money(booking.getPassengerPayableMinor(), booking.getCurrency()));
	}

	/** The one its next rides are published on: the route's current one, not the one the driver once chose. */
	private RouteVersion version(Schedule schedule) {
		return version(routes, schedule);
	}

	static RouteVersion version(RouteCatalog routes, Schedule schedule) {
		RouteVersion chosen = routes.find(schedule.routeVersionId()).orElseThrow();
		return chosen.current() ? chosen : routes.current(chosen.route().id()).orElse(chosen);
	}

	private Map<UUID, PlaceView> stops(UUID pickup, UUID dropoff) {
		return places.findAll(Set.of(pickup, dropoff));
	}

	private BookingDriver driver(Schedule schedule) {
		return new BookingDriver(driverNames.firstNames(Set.of(schedule.driverId())).get(schedule.driverId()),
				driverPhotos.shown(Set.of(schedule.driverId())).get(schedule.driverId()));
	}

	private static RepeatStop stop(PlaceView place, String time) {
		return new RepeatStop(place.id(), place.nameEn(), place.nameAm(), place.location(), time);
	}

	/** By the typical times of the route, like the plan of every ride of the schedule. */
	private static String time(RouteVersion version, UUID placeId, LocalTime departure) {
		return version.stops()
			.stream()
			.filter(stop -> stop.placeId().equals(placeId))
			.findFirst()
			.map(stop -> HH_MM.format(departure.plusSeconds(stop.typicalOffsetS())))
			.orElse(null);
	}

}
