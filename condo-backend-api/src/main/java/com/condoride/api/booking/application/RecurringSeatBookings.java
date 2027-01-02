package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntPredicate;

import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.RepeatCommands.NewRepeat;
import com.condoride.api.booking.application.RepeatCommands.PreviewRequest;
import com.condoride.api.booking.application.RepeatCommands.RepeatPatch;
import com.condoride.api.booking.application.RepeatOffers.Offer;
import com.condoride.api.booking.application.RepeatOffers.Wish;
import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.booking.application.RepeatViews.Preview;
import com.condoride.api.booking.application.RepeatViews.RecurringSeatBooking;
import com.condoride.api.booking.application.RepeatedDays.Booked;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.RepeatStore;
import com.condoride.api.geo.application.RouteCatalog;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.ride.application.RideSchedules;
import com.condoride.api.ride.application.RideSchedules.Occurrence;
import com.condoride.api.ride.application.RideSchedules.Schedule;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;
import tools.jackson.databind.JsonNode;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A passenger's repeating seat bookings (API specification §3.14). Somebody else's is {@code NOT_FOUND}.
 *
 * <p>A request first changes the repeating booking under the passenger's lock and commits that; {@link RepeatedDays}
 * then books and releases the days, each on its own. If the process stops in between, the hourly round finishes it.
 */
@Service
public class RecurringSeatBookings {

	/** So far ahead a day can be skipped; it keeps the table free of days nobody will reach. */
	private static final int SKIP_YEARS = 1;

	private final RepeatStore repeats;

	private final BookingStore bookings;

	private final RideSchedules schedules;

	private final Rides rides;

	private final RouteCatalog routes;

	private final RepeatOffers offers;

	private final RepeatedDays days;

	private final RepeatAssembler views;

	private final RateLimiter rateLimiter;

	private final RepeatProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	RecurringSeatBookings(RepeatStore repeats, BookingStore bookings, RideSchedules schedules, Rides rides,
			RouteCatalog routes, RepeatOffers offers, RepeatedDays days, RepeatAssembler views, RateLimiter rateLimiter,
			RepeatProperties properties, TransactionTemplate tx, Clock clock) {
		this.repeats = repeats;
		this.bookings = bookings;
		this.schedules = schedules;
		this.rides = rides;
		this.routes = routes;
		this.offers = offers;
		this.days = days;
		this.views = views;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	/** Reserves nothing. */
	public Preview preview(UUID passengerId, PreviewRequest request) {
		rateLimiter.hit("booking:repeat-preview:" + passengerId, properties.previewsPerPassenger());
		Ride ride = rides.find(request.rideId())
			.filter(found -> found.status() != RideStatus.DRAFT)
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		Occurrence occurrence = schedules.occurrences(List.of(ride.id())).get(ride.id());
		if (occurrence == null) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.repeat.noSchedule");
		}
		Schedule schedule = schedules.find(occurrence.scheduleId()).orElseThrow();
		requireRepeatable(schedule, passengerId);
		int chosen = chosen(request.daysOfWeek() == null ? schedule.daysOfWeek() : request.daysOfWeek(), schedule);
		if (!RepeatOffers.serves(ride, request.pickupPlaceId(), request.dropoffPlaceId())) {
			throw new ApiException(ErrorCode.INVALID_STOPS);
		}
		Instant now = now();
		Wish wish = new Wish(passengerId, schedule, schedule.departureTime(), request.pickupPlaceId(),
				request.dropoffPlaceId(), request.seats(), Map.of());
		List<Offer> offered = offers.of(wish, now)
			.stream()
			.filter(offer -> RepeatRules.runsOn(schedule.daysOfWeek(), offer.day()))
			.toList();
		Money payable = RepeatAssembler
			.highest(offered.stream().filter(offer -> RepeatRules.runsOn(chosen, offer.day())).toList())
			.orElseGet(() -> offers.price(ride, request.pickupPlaceId(), request.dropoffPlaceId(), request.seats()));
		return views.preview(wish, chosen, payable, offered, now);
	}

	/** Books the coming days at once, as far as there are seats. That none could be booked is no error. */
	public RecurringSeatBooking create(UUID passengerId, NewRepeat request) {
		if (request.paymentMethod() != PaymentMethod.CASH) {
			throw new ApiException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
		}
		Schedule schedule = schedules.find(request.scheduleId())
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		requireRepeatable(schedule, passengerId);
		Instant now = now();
		LocalDate today = RepeatedDays.today(now);
		requireComing(request.validUntil(), today);
		if (request.agreedPayable().isNegative()) {
			throw FieldErrors.of("agreedPayable", "must not be negative");
		}
		RecurringSeatBookingsRecord repeat = new RecurringSeatBookingsRecord().setId(Ids.newId())
			.setPassengerUserId(passengerId)
			.setScheduleId(schedule.id())
			.setPickupPlaceId(request.pickupPlaceId())
			.setDropoffPlaceId(request.dropoffPlaceId())
			.setSeats(request.seats().shortValue())
			.setDaysOfWeek((short) chosen(request.daysOfWeek(), schedule))
			.setValidFrom(today)
			.setValidUntil(request.validUntil())
			.setPaymentMethod(PaymentMethod.CASH.name())
			.setAgreedDepartureTime(LocalTime.parse(request.agreedDepartureTime()))
			.setAgreedPayableMinor(request.agreedPayable().amountMinor())
			.setCurrency(request.agreedPayable().currency())
			.setStatus(RepeatStatus.ACTIVE.name())
			.setConsecutiveNoShows((short) 0)
			.setCreatedAt(now)
			.setUpdatedAt(now)
			.setVersion(0);
		List<Offer> offered = offers.of(views.wish(repeat, schedule, schedule.departureTime(), now), now);
		requireServed(repeat, schedule, offered);
		requireAsAgreed(repeat, schedule, offered);
		tx.executeWithoutResult(status -> {
			bookings.lockPassenger(passengerId);
			requireNotRepeated(passengerId, schedule.id());
			repeats.insert(repeat);
		});
		List<Booked> booked = days.bookAll(repeat);
		days.toldMissed(repeat.getId());
		days.tellBooked(repeat, booked, true);
		return get(passengerId, repeat.getId());
	}

	/** Active and paused ones, oldest first. */
	public List<RecurringSeatBooking> list(UUID passengerId) {
		return repeats.openOf(passengerId).stream().map(views::view).toList();
	}

	public RecurringSeatBooking get(UUID passengerId, UUID id) {
		return views.view(own(passengerId, id));
	}

	/** @param ifMatch accepted versions, or {@code null} for any */
	public RecurringSeatBooking update(UUID passengerId, UUID id, IntPredicate ifMatch, RepeatPatch patch) {
		RecurringSeatBookingsRecord changed = tx.execute(status -> {
			RecurringSeatBookingsRecord repeat = lockOwn(passengerId, id);
			if (ifMatch != null && !ifMatch.test(repeat.getVersion())) {
				throw new ApiException(ErrorCode.PRECONDITION_FAILED);
			}
			requireNotEnded(repeat);
			apply(repeat, patch);
			repeats.update(repeat, now());
			return repeat;
		});
		List<BookingsRecord> released = days.release(changed);
		if (RepeatRules.is(changed, RepeatStatus.ACTIVE)) {
			List<Booked> booked = days.bookAll(changed);
			days.toldMissed(id);
			days.tellBooked(changed, booked, false);
		}
		days.tellReleased(changed, released);
		return get(passengerId, id);
	}

	private void apply(RecurringSeatBookingsRecord repeat, RepeatPatch patch) {
		boolean wasActive = RepeatRules.is(repeat, RepeatStatus.ACTIVE);
		RepeatStatus target = patch.status() == null ? RepeatStatus.valueOf(repeat.getStatus()) : patch.status();
		boolean agrees = patch.agreedDepartureTime() != null || patch.agreedPayable() != null;
		if (agrees && target != RepeatStatus.ACTIVE) {
			throw FieldErrors.of(patch.agreedPayable() != null ? "agreedPayable" : "agreedDepartureTime",
					"only while active or with status ACTIVE");
		}
		if (patch.agreedPayable() != null && patch.agreedPayable().isNegative()) {
			throw FieldErrors.of("agreedPayable", "must not be negative");
		}
		Schedule schedule = schedules.find(repeat.getScheduleId()).orElseThrow();
		if (patch.daysOfWeek() != null) {
			repeat.setDaysOfWeek((short) chosen(patch.daysOfWeek(), schedule));
		}
		if (patch.validUntil() != null) {
			repeat.setValidUntil(lastDay(patch.validUntil()));
			requireComing(repeat.getValidUntil(), RepeatedDays.today(now()));
		}
		if (target == RepeatStatus.ENDED) {
			RepeatRules.end(repeat, EndReason.PASSENGER);
			return;
		}
		if (target == RepeatStatus.PAUSED) {
			if (patch.status() != null) {
				RepeatRules.pause(repeat, PauseReason.PASSENGER);
			}
			return;
		}
		if (!wasActive) {
			resume(repeat, patch, schedule);
		}
		if (patch.agreedDepartureTime() != null) {
			repeat.setAgreedDepartureTime(LocalTime.parse(patch.agreedDepartureTime()));
		}
		if (patch.agreedPayable() != null) {
			repeat.setAgreedPayableMinor(patch.agreedPayable().amountMinor())
				.setCurrency(patch.agreedPayable().currency());
		}
		if (!wasActive || agrees || patch.daysOfWeek() != null || patch.validUntil() != null) {
			Instant now = now();
			requireAsAgreed(repeat, schedule,
					offers.of(views.wish(repeat, schedule, schedule.departureTime(), now), now));
		}
	}

	private static void resume(RecurringSeatBookingsRecord repeat, RepeatPatch patch, Schedule schedule) {
		if (schedule.status() == ScheduleStatus.ENDED) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.repeat.noSchedule");
		}
		boolean asked = RepeatRules.paused(repeat, PauseReason.TIME_CHANGED)
				|| RepeatRules.paused(repeat, PauseReason.FARE_CHANGED);
		if (asked && (patch.agreedDepartureTime() == null || patch.agreedPayable() == null)) {
			throw new ApiException(ErrorCode.QUOTE_CHANGED);
		}
		repeat.setStatus(RepeatStatus.ACTIVE.name()).setPauseReason(null).setConsecutiveNoShows((short) 0);
	}

	/** Skipping a skipped day again changes nothing. */
	public RecurringSeatBooking skip(UUID passengerId, UUID id, LocalDate day) {
		tx.executeWithoutResult(status -> {
			RecurringSeatBookingsRecord repeat = lockOwn(passengerId, id);
			requireChosen(repeat, day);
			days.skip(repeat, day, now());
		});
		return get(passengerId, id);
	}

	public RecurringSeatBooking unskip(UUID passengerId, UUID id, LocalDate day) {
		RecurringSeatBookingsRecord repeat = tx.execute(status -> {
			RecurringSeatBookingsRecord locked = lockOwn(passengerId, id);
			requireChosen(locked, day);
			repeats.unskip(id, day);
			return locked;
		});
		if (RepeatRules.wants(repeat, day)) {
			List<Booked> booked = schedules.on(repeat.getScheduleId(), day)
				.flatMap(occurrence -> days.book(repeat, occurrence))
				.map(List::of)
				.orElse(List.of());
			days.toldMissed(id);
			days.tellBooked(repeat, booked, false);
		}
		return get(passengerId, id);
	}

	// ------------------------------------------------------------------------------------------------ rules

	private void requireRepeatable(Schedule schedule, UUID passengerId) {
		if (schedule.driverId().equals(passengerId)) {
			throw new ApiException(ErrorCode.RIDE_NOT_BOOKABLE, "problem.booking.ownRide");
		}
		// Before the state: whoever repeats it wants to get there.
		requireNotRepeated(passengerId, schedule.id());
		if (schedule.status() != ScheduleStatus.ACTIVE) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.repeat.noSchedule");
		}
		if (!schedule.cashAllowed()) {
			throw new ApiException(ErrorCode.PAYMENT_METHOD_NOT_ALLOWED);
		}
	}

	private void requireNotRepeated(UUID passengerId, UUID scheduleId) {
		repeats.open(passengerId, scheduleId).ifPresent(repeat -> {
			throw new ApiException(ErrorCode.ALREADY_REPEATED, null, null,
					Map.of("recurringBookingId", repeat.getId()));
		});
	}

	private static int chosen(int daysOfWeek, Schedule schedule) {
		int chosen = daysOfWeek & schedule.daysOfWeek();
		if (chosen == 0) {
			throw FieldErrors.of("daysOfWeek", "the driver goes on none of these days");
		}
		return chosen;
	}

	private static void requireComing(LocalDate validUntil, LocalDate today) {
		if (validUntil != null && validUntil.isBefore(today)) {
			throw FieldErrors.of("validUntil", "must not be in the past");
		}
	}

	/** By a coming ride, or by the route when none is published at the moment. */
	private void requireServed(RecurringSeatBookingsRecord repeat, Schedule schedule, List<Offer> offered) {
		UUID pickup = repeat.getPickupPlaceId();
		UUID dropoff = repeat.getDropoffPlaceId();
		boolean served = offered.isEmpty() ? onRoute(schedule, pickup, dropoff)
				: offered.stream().anyMatch(offer -> RepeatOffers.serves(offer.ride(), pickup, dropoff));
		if (!served) {
			throw new ApiException(ErrorCode.INVALID_STOPS);
		}
	}

	private boolean onRoute(Schedule schedule, UUID pickup, UUID dropoff) {
		List<RouteCatalog.Stop> stops = RepeatAssembler.version(routes, schedule).stops();
		return stops.stream()
			.filter(from -> from.placeId().equals(pickup) && from.pickupAllowed())
			.anyMatch(from -> stops.stream()
				.anyMatch(to -> to.placeId().equals(dropoff) && to.dropoffAllowed() && from.seq() < to.seq()));
	}

	/** Otherwise the first day booked would pause it at once. */
	private static void requireAsAgreed(RecurringSeatBookingsRecord repeat, Schedule schedule, List<Offer> offered) {
		Money agreed = RepeatAssembler.agreedPayable(repeat);
		boolean dearer = offered.stream()
			.filter(offer -> offer.open() && RepeatRules.covers(repeat, offer.day()))
			.anyMatch(offer -> RepeatAssembler.dearer(offer.price(), agreed));
		if (dearer || !schedule.departureTime().equals(repeat.getAgreedDepartureTime())) {
			throw new ApiException(ErrorCode.QUOTE_CHANGED);
		}
	}

	private void requireChosen(RecurringSeatBookingsRecord repeat, LocalDate day) {
		requireNotEnded(repeat);
		LocalDate today = RepeatedDays.today(now());
		if (day.isBefore(today) || day.isAfter(today.plusYears(SKIP_YEARS)) || !RepeatRules.covers(repeat, day)) {
			throw FieldErrors.of("date", "must be a coming day of this repeating booking");
		}
	}

	private static void requireNotEnded(RecurringSeatBookingsRecord repeat) {
		if (RepeatRules.is(repeat, RepeatStatus.ENDED)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.repeat.ended");
		}
	}

	private static LocalDate lastDay(JsonNode value) {
		if (value.isNull()) {
			return null;
		}
		try {
			return LocalDate.parse(value.asString());
		}
		catch (DateTimeParseException ex) {
			throw FieldErrors.of("validUntil", "must be YYYY-MM-DD");
		}
	}

	private RecurringSeatBookingsRecord lockOwn(UUID passengerId, UUID id) {
		bookings.lockPassenger(passengerId);
		return own(passengerId, id);
	}

	private RecurringSeatBookingsRecord own(UUID passengerId, UUID id) {
		return repeats.find(id)
			.filter(repeat -> repeat.getPassengerUserId().equals(passengerId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
