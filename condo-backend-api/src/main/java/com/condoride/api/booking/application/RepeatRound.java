package com.condoride.api.booking.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.booking.application.RepeatedDays.Booked;
import com.condoride.api.booking.infrastructure.RepeatStore;
import com.condoride.api.ride.application.RideSchedules;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Component;

/**
 * The hourly look at every repeating booking, in the order in which they began: books days that were missed or never
 * tried, finishes what a crash interrupted, and ends what is over (technical design §10.4).
 */
@Component
class RepeatRound {

	private static final Logger log = LoggerFactory.getLogger(RepeatRound.class);

	private final RepeatStore repeats;

	private final RideSchedules schedules;

	private final RepeatedDays days;

	private final Clock clock;

	RepeatRound(RepeatStore repeats, RideSchedules schedules, RepeatedDays days, Clock clock) {
		this.repeats = repeats;
		this.schedules = schedules;
		this.days = days;
		this.clock = clock;
	}

	void run() {
		int booked = 0;
		for (UUID id : repeats.toTend(clock.instant())) {
			try {
				booked += tend(id);
			}
			catch (RuntimeException ex) {
				log.error("Could not look after repeating booking {}", id, ex);
			}
		}
		if (booked > 0) {
			log.info("Repeating bookings: {} days booked", booked);
		}
	}

	/** @return days booked */
	int tend(UUID id) {
		RecurringSeatBookingsRecord repeat = repeats.find(id).orElseThrow();
		days.tellReleased(repeat, days.release(repeat));
		if (RepeatRules.is(repeat, RepeatStatus.ENDED)) {
			return 0;
		}
		if (schedules.find(repeat.getScheduleId()).orElseThrow().status() == ScheduleStatus.ENDED) {
			days.end(id, repeat.getPassengerUserId(), EndReason.DRIVER);
			return 0;
		}
		if (days.expired(repeat, RepeatedDays.today(clock.instant()))) {
			days.end(id, repeat.getPassengerUserId(), EndReason.EXPIRED);
			return 0;
		}
		if (!RepeatRules.is(repeat, RepeatStatus.ACTIVE)) {
			return 0;
		}
		List<Booked> booked = days.bookAll(repeat);
		days.tellBooked(repeat, booked.stream().filter(Booked::afterMiss).toList(), false);
		days.tellMissed(repeat);
		return booked.size();
	}

}
