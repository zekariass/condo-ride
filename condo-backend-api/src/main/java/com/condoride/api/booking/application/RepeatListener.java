package com.condoride.api.booking.application;

import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;

import com.condoride.api.booking.application.BookingEvents.PassengerDroppedOff;
import com.condoride.api.booking.application.BookingEvents.PassengerNoShow;
import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.booking.infrastructure.RepeatStore;
import com.condoride.api.platform.events.ProcessedEvents;
import com.condoride.api.ride.application.RideEvents.RidePublished;
import com.condoride.api.ride.application.RideEvents.ScheduleEnded;
import com.condoride.api.ride.application.RideSchedules;
import com.condoride.api.ride.application.RideSchedules.Occurrence;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * What happens to rides, for the repeating bookings on them (technical design §10.4). Like
 * {@code @ApplicationModuleListener} (after the commit, on another thread, delivered again until it succeeds), except
 * that there is no transaction around it: every passenger's day has its own.
 */
@Component
class RepeatListener {

	/** A schedule that begins publishes two weeks of rides at once; those that wait hold no database connection. */
	private static final int AT_A_TIME = 2;

	private static final Logger log = LoggerFactory.getLogger(RepeatListener.class);

	private final RepeatStore repeats;

	private final BookingStore bookings;

	private final RideSchedules schedules;

	private final RepeatedDays days;

	private final RepeatNotices notices;

	private final ProcessedEvents processed;

	private final RepeatProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Semaphore turns = new Semaphore(AT_A_TIME, true);

	RepeatListener(RepeatStore repeats, BookingStore bookings, RideSchedules schedules, RepeatedDays days,
			RepeatNotices notices, ProcessedEvents processed, RepeatProperties properties, TransactionTemplate tx,
			Clock clock) {
		this.repeats = repeats;
		this.bookings = bookings;
		this.schedules = schedules;
		this.days = days;
		this.notices = notices;
		this.processed = processed;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	/**
	 * Who began to repeat first is served first. A missed day is told at once only when it is today or tomorrow: the
	 * others wait for the hourly round, so that a schedule publishing many days at once leads to one message about them.
	 */
	@Async
	@TransactionalEventListener
	void on(RidePublished event) {
		if (event.scheduleId() == null) {
			return;
		}
		turns.acquireUninterruptibly();
		try {
			Occurrence day = schedules.occurrences(Set.of(event.rideId())).get(event.rideId());
			boolean soon = !day.day().isAfter(RepeatedDays.today(clock.instant()).plusDays(1));
			for (RecurringSeatBookingsRecord repeat : repeats.openOn(event.scheduleId())) {
				days.book(repeat, day);
				if (soon) {
					days.tellMissed(repeat);
				}
			}
		}
		finally {
			turns.release();
		}
	}

	@Async
	@TransactionalEventListener
	void on(ScheduleEnded event) {
		for (RecurringSeatBookingsRecord repeat : repeats.openOn(event.scheduleId())) {
			try {
				days.end(repeat.getId(), repeat.getPassengerUserId(), EndReason.DRIVER);
			}
			catch (RuntimeException ex) {
				// The hourly round ends it.
				log.error("Could not end repeating booking {}", repeat.getId(), ex);
			}
		}
	}

	@Async
	@TransactionalEventListener
	void on(PassengerNoShow event) {
		RecurringSeatBookingsRecord paused = tx.execute(status -> {
			RecurringSeatBookingsRecord repeat = counting(event.bookingId(), event.passengerId(), event.eventId());
			if (repeat == null) {
				return null;
			}
			int inARow = repeat.getConsecutiveNoShows() + 1;
			if (inARow < properties.noShowLimit()) {
				repeats.setNoShows(repeat.getId(), inARow);
				return null;
			}
			RepeatRules.pause(repeat, PauseReason.NO_SHOWS);
			repeats.update(repeat.setConsecutiveNoShows((short) inARow), clock.instant());
			notices.pausedNoShows(repeat);
			return repeat;
		});
		if (paused != null) {
			days.tellReleased(paused, days.release(paused));
		}
	}

	@Async
	@TransactionalEventListener
	void on(PassengerDroppedOff event) {
		tx.executeWithoutResult(status -> {
			RecurringSeatBookingsRecord repeat = counting(event.bookingId(), event.passengerId(), event.eventId());
			if (repeat != null && repeat.getConsecutiveNoShows() > 0) {
				repeats.setNoShows(repeat.getId(), 0);
			}
		});
	}

	/** The active repeating booking that made this one, locked, or {@code null}; once per event. */
	private RecurringSeatBookingsRecord counting(UUID bookingId, UUID passengerId, UUID eventId) {
		BookingsRecord booking = bookings.find(bookingId).orElseThrow();
		if (booking.getRecurringSeatBookingId() == null || !processed.markProcessed("booking.repeat-attendance", eventId)) {
			return null;
		}
		bookings.lockPassenger(passengerId);
		RecurringSeatBookingsRecord repeat = repeats.find(booking.getRecurringSeatBookingId()).orElseThrow();
		return RepeatRules.is(repeat, RepeatStatus.ACTIVE) ? repeat : null;
	}

}
