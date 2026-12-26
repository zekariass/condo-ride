package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.BookingTypes.CancelledBy;
import com.condoride.api.booking.application.Bookings.NotAgreed;
import com.condoride.api.booking.application.RepeatTypes.DayState;
import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.MissReason;
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.RepeatStore;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.RideSchedules;
import com.condoride.api.ride.application.RideSchedules.Occurrence;
import com.condoride.api.ride.application.RideSchedules.Schedule;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingDaysRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Books and releases the days of repeating bookings, whoever asks (technical design §10.4). Every day has a transaction
 * of its own, which takes the passenger's lock and then reads the repeating booking again. All changes of it take that
 * lock too, so nothing is booked for a day the passenger has just given up, and a round can be repeated or meet another
 * one without harm. Not to be called inside a transaction.
 */
@Component
class RepeatedDays {

	/** Reason code of a booking that ended together with, or because of, its repeating booking. */
	static final String RELEASED = "REPEAT_RELEASED";

	/** What a passenger sees on a day that was cancelled because of missed rides. */
	private static final String SHOWN_NO_SHOWS = "REPEAT_PAUSED";

	private static final Logger log = LoggerFactory.getLogger(RepeatedDays.class);

	private final Bookings bookings;

	private final BookingStore store;

	private final RepeatStore repeats;

	private final RideSchedules schedules;

	private final Rides rides;

	private final BookingTransitions transitions;

	private final CancellationTerms cancellation;

	private final RepeatNotices notices;

	private final TransactionTemplate tx;

	private final Clock clock;

	RepeatedDays(Bookings bookings, BookingStore store, RepeatStore repeats, RideSchedules schedules, Rides rides,
			BookingTransitions transitions, CancellationTerms cancellation, RepeatNotices notices,
			TransactionTemplate tx, Clock clock) {
		this.bookings = bookings;
		this.store = store;
		this.repeats = repeats;
		this.schedules = schedules;
		this.rides = rides;
		this.transitions = transitions;
		this.cancellation = cancellation;
		this.notices = notices;
		this.tx = tx;
		this.clock = clock;
	}

	/** @param afterMiss the passenger had been told that this day is not booked */
	record Booked(BookingsRecord booking, boolean afterMiss) {
	}

	// ------------------------------------------------------------------------------------------------ booking

	/** Every coming day that is wanted and has no booking yet. @return those booked now, soonest first */
	List<Booked> bookAll(RecurringSeatBookingsRecord repeat) {
		Instant now = now();
		Map<LocalDate, RecurringSeatBookingDaysRecord> marks = repeats.days(repeat.getId(), today(now));
		List<Occurrence> wanted = schedules.leavingAfter(repeat.getScheduleId(), now)
			.stream()
			.filter(day -> RepeatRules.wants(repeat, day.day()))
			.filter(day -> !marks.containsKey(day.day())
					|| !DayState.SKIPPED.name().equals(marks.get(day.day()).getStatus()))
			.toList();
		Map<UUID, BookingsRecord> taken = repeats.active(repeat.getPassengerUserId(),
				wanted.stream().map(Occurrence::rideId).toList());
		List<Booked> booked = new ArrayList<>();
		for (Occurrence day : wanted) {
			if (!taken.containsKey(day.rideId())) {
				book(repeat, day).ifPresent(booked::add);
			}
		}
		return booked;
	}

	/**
	 * One day. When it cannot be booked, that is written down; when it is not as agreed, the repeating booking is paused.
	 * Never fails: what goes wrong unexpectedly is logged, and the next round tries again.
	 */
	Optional<Booked> book(RecurringSeatBookingsRecord unlocked, Occurrence day) {
		UUID id = unlocked.getId();
		UUID passengerId = unlocked.getPassengerUserId();
		int[] agreed = { unlocked.getVersion() };
		try {
			return Optional.ofNullable(tx.execute(status -> {
				store.lockPassenger(passengerId);
				RecurringSeatBookingsRecord repeat = repeats.find(id).orElseThrow();
				agreed[0] = repeat.getVersion();
				if (!RepeatRules.wants(repeat, day.day()) || repeats.skipped(id, day.day())) {
					return null;
				}
				Ride ride = rides.lock(day.rideId()).orElseThrow();
				Instant now = now();
				if (store.hasActive(ride.id(), passengerId) || tooLate(ride, now)) {
					return null;
				}
				BookingsRecord booking = bookings.createRepeated(repeat, ride, now);
				return new Booked(booking, repeats.booked(id, day.day()));
			}));
		}
		catch (NotAgreed ex) {
			notAgreed(id, passengerId, day, agreed[0], ex.reason());
		}
		catch (ApiException ex) {
			if (ex.code() != ErrorCode.DUPLICATE_ACTIVE_BOOKING) {
				missed(id, passengerId, day, reason(ex.code()));
			}
		}
		catch (RuntimeException ex) {
			log.error("Could not book ride {} for repeating booking {}", day.rideId(), id, ex);
		}
		return Optional.empty();
	}

	/** Booking has closed, or the ride has left: nothing to try and nothing to tell. */
	private static boolean tooLate(Ride ride, Instant now) {
		return RideStatus.NOT_STARTED.contains(ride.status()) ? !now.isBefore(ride.bookingCutoffAt())
				: !now.isBefore(ride.departureAt());
	}

	private static MissReason reason(ErrorCode code) {
		return switch (code) {
			case SEATS_UNAVAILABLE -> MissReason.FULL;
			case OVERLAPPING_BOOKING -> MissReason.OVERLAPPING_BOOKING;
			case CASH_NOT_AVAILABLE, PAYMENT_METHOD_NOT_ALLOWED -> MissReason.CASH_NOT_AVAILABLE;
			default -> MissReason.NOT_AVAILABLE;
		};
	}

	/** In a transaction of its own, because the refusal has undone the other one: everything is asked again. */
	private void missed(UUID id, UUID passengerId, Occurrence day, MissReason reason) {
		tx.executeWithoutResult(status -> {
			store.lockPassenger(passengerId);
			RecurringSeatBookingsRecord repeat = repeats.find(id).orElseThrow();
			if (!RepeatRules.wants(repeat, day.day()) || repeats.skipped(id, day.day())
					|| store.hasActive(day.rideId(), passengerId)) {
				return;
			}
			Instant now = now();
			// Whoever lost a booking on it when the ride was cancelled has been told about that.
			boolean known = reason == MissReason.NOT_AVAILABLE && store.exists(day.rideId(), passengerId);
			repeats.miss(id, day.day(), reason, known ? now : null, now);
		});
	}

	/** @param version what the passenger had agreed to when the ride was looked at */
	private void notAgreed(UUID id, UUID passengerId, Occurrence day, int version, PauseReason reason) {
		boolean olderRide = reason == PauseReason.TIME_CHANGED && schedules.find(day.scheduleId())
			.map(Schedule::departureTime)
			.filter(repeats.find(id).orElseThrow().getAgreedDepartureTime()::equals)
			.isPresent();
		if (olderRide) {
			missed(id, passengerId, day, MissReason.OTHER_TIME);
			return;
		}
		tx.executeWithoutResult(status -> {
			store.lockPassenger(passengerId);
			RecurringSeatBookingsRecord repeat = repeats.find(id).orElseThrow();
			if (repeat.getVersion() != version || !RepeatRules.is(repeat, RepeatStatus.ACTIVE)) {
				return;
			}
			RepeatRules.pause(repeat, reason);
			repeats.update(repeat, now());
			notices.pausedChanged(repeat);
		});
	}

	// ------------------------------------------------------------------------------------------------ releasing

	/** Cancels what it has booked for days it gives up, as long as that is free. @return the bookings cancelled */
	List<BookingsRecord> release(RecurringSeatBookingsRecord repeat) {
		List<BookingsRecord> coming = repeats.confirmedOf(repeat.getId(), now());
		Map<UUID, Occurrence> days = schedules
			.occurrences(coming.stream().map(BookingsRecord::getRideId).collect(Collectors.toSet()));
		List<BookingsRecord> released = new ArrayList<>();
		for (BookingsRecord booking : coming) {
			LocalDate day = days.get(booking.getRideId()).day();
			if (!RepeatRules.gaveUp(repeat, day)) {
				continue;
			}
			try {
				if (Boolean.TRUE.equals(tx.execute(status -> release(repeat, booking.getId(), booking.getRideId(), day)))) {
					released.add(booking);
				}
			}
			catch (RuntimeException ex) {
				log.error("Could not release booking {} of repeating booking {}", booking.getId(), repeat.getId(), ex);
			}
		}
		return released;
	}

	private boolean release(RecurringSeatBookingsRecord unlocked, UUID bookingId, UUID rideId, LocalDate day) {
		store.lockPassenger(unlocked.getPassengerUserId());
		RecurringSeatBookingsRecord repeat = repeats.find(unlocked.getId()).orElseThrow();
		// Resumed or chosen again meanwhile.
		if (!RepeatRules.gaveUp(repeat, day)) {
			return false;
		}
		Ride ride = rides.lock(rideId).orElseThrow();
		BookingsRecord booking = store.find(bookingId).orElseThrow();
		Instant now = now();
		if (!freeToCancel(booking, ride, now)) {
			return false;
		}
		return RepeatRules.paused(repeat, PauseReason.NO_SHOWS)
				? transitions.cancel(booking, CancelledBy.SYSTEM, null, SHOWN_NO_SHOWS, RELEASED, now)
				: transitions.cancel(booking, CancelledBy.PASSENGER, repeat.getPassengerUserId(), null, RELEASED, now);
	}

	boolean freeToCancel(BookingsRecord booking, Ride ride, Instant now) {
		return Bookings.cancellable(booking, ride) && cancellation.free(booking, ride.departureAt(), now);
	}

	/**
	 * Leaves one day out, and cancels its booking if this repeating booking made it. The caller has the passenger locked,
	 * in its transaction.
	 */
	void skip(RecurringSeatBookingsRecord repeat, LocalDate day, Instant now) {
		UUID passengerId = repeat.getPassengerUserId();
		schedules.on(repeat.getScheduleId(), day).flatMap(occurrence -> rides.lock(occurrence.rideId())).ifPresent(ride -> {
			BookingsRecord booking = repeats.active(passengerId, List.of(ride.id())).get(ride.id());
			if (booking == null) {
				return;
			}
			if (!repeat.getId().equals(booking.getRecurringSeatBookingId()) || !freeToCancel(booking, ride, now)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.repeat.cancelByItself");
			}
			// By itself, so the driver hears of it as of any other cancellation.
			transitions.cancel(booking, CancelledBy.PASSENGER, passengerId, null, "PASSENGER_CANCELLED", now);
		});
		repeats.skip(repeat.getId(), day, now);
	}

	// ------------------------------------------------------------------------------------------------ the end, and messages

	/** The driver ended the schedule, or the last day is over. @return {@code false} when it had ended before */
	boolean end(UUID id, UUID passengerId, EndReason reason) {
		return Boolean.TRUE.equals(tx.execute(status -> {
			store.lockPassenger(passengerId);
			RecurringSeatBookingsRecord repeat = repeats.find(id).orElseThrow();
			if (RepeatRules.is(repeat, RepeatStatus.ENDED)
					|| reason == EndReason.EXPIRED && !expired(repeat, today(now()))) {
				return false;
			}
			RepeatRules.end(repeat, reason);
			repeats.update(repeat, now());
			notices.ended(repeat);
			return true;
		}));
	}

	boolean expired(RecurringSeatBookingsRecord repeat, LocalDate today) {
		return repeat.getValidUntil() != null && repeat.getValidUntil().isBefore(today)
				|| schedules.find(repeat.getScheduleId())
					.map(Schedule::validUntil)
					.filter(last -> last.isBefore(today))
					.isPresent();
	}

	/** One message about every missed day the passenger does not know of yet. */
	void tellMissed(RecurringSeatBookingsRecord unlocked) {
		tx.executeWithoutResult(status -> {
			store.lockPassenger(unlocked.getPassengerUserId());
			RecurringSeatBookingsRecord repeat = repeats.find(unlocked.getId()).orElseThrow();
			if (!RepeatRules.is(repeat, RepeatStatus.ACTIVE)) {
				return;
			}
			List<LocalDate> days = repeats.untold(repeat.getId());
			if (days.isEmpty()) {
				return;
			}
			Instant now = now();
			Map<LocalDate, UUID> coming = schedules.leavingAfter(repeat.getScheduleId(), now)
				.stream()
				.filter(day -> days.contains(day.day()))
				.collect(Collectors.toMap(Occurrence::day, Occurrence::rideId));
			// The passenger may have booked one by hand since.
			Map<UUID, BookingsRecord> booked = repeats.active(repeat.getPassengerUserId(), coming.values());
			List<UUID> missed = days.stream()
				.map(coming::get)
				.filter(ride -> ride != null && !booked.containsKey(ride))
				.toList();
			if (!missed.isEmpty()) {
				notices.missed(repeat, missed.size(), rides.find(missed.getFirst()).orElseThrow());
			}
			repeats.told(repeat.getId(), now);
		});
	}

	/** The answer to a request shows every day, so no message has to. */
	void toldMissed(UUID id) {
		tx.executeWithoutResult(status -> repeats.told(id, now()));
	}

	/**
	 * What a change has booked, in one message to each side. Only a message is lost if this fails, never a booking.
	 *
	 * @param evenNone the passenger has just begun to repeat, and hears of it also when no day could be booked
	 */
	void tellBooked(RecurringSeatBookingsRecord repeat, List<Booked> booked, boolean evenNone) {
		if (!booked.isEmpty() || evenNone) {
			tell(repeat, () -> notices.booked(repeat, booked.stream().map(Booked::booking).toList(), evenNone));
		}
	}

	/** The driver: seats are free again. */
	void tellReleased(RecurringSeatBookingsRecord repeat, List<BookingsRecord> released) {
		if (!released.isEmpty()) {
			tell(repeat, () -> notices.released(repeat, released));
		}
	}

	private void tell(RecurringSeatBookingsRecord repeat, Runnable message) {
		try {
			tx.executeWithoutResult(status -> message.run());
		}
		catch (RuntimeException ex) {
			log.error("Could not write the messages about repeating booking {}", repeat.getId(), ex);
		}
	}

	static LocalDate today(Instant now) {
		return LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
