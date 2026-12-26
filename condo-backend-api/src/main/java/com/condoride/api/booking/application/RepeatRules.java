package com.condoride.api.booking.application;

import java.time.DayOfWeek;
import java.time.LocalDate;

import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.jooq.booking.tables.records.RecurringSeatBookingsRecord;

/** Which days a repeating booking wants, and which it has given up (technical design §10.4). */
final class RepeatRules {

	private RepeatRules() {
	}

	static boolean runsOn(int mask, LocalDate day) {
		return (mask & 1 << (day.getDayOfWeek().getValue() - DayOfWeek.MONDAY.getValue())) != 0;
	}

	/** A chosen day within the validity, whatever the status. */
	static boolean covers(RecurringSeatBookingsRecord repeat, LocalDate day) {
		return runsOn(repeat.getDaysOfWeek(), day) && !day.isBefore(repeat.getValidFrom())
				&& (repeat.getValidUntil() == null || !day.isAfter(repeat.getValidUntil()));
	}

	/** To be booked, unless it is skipped. */
	static boolean wants(RecurringSeatBookingsRecord repeat, LocalDate day) {
		return is(repeat, RepeatStatus.ACTIVE) && covers(repeat, day);
	}

	/**
	 * Its booking is to be cancelled if that is still free. Not when the driver ended the schedule, nor while the
	 * passenger is asked about a new time or price: what is booked then is as agreed.
	 */
	static boolean gaveUp(RecurringSeatBookingsRecord repeat, LocalDate day) {
		if (EndReason.DRIVER.name().equals(repeat.getEndReason())) {
			return false;
		}
		return !covers(repeat, day) || EndReason.PASSENGER.name().equals(repeat.getEndReason())
				|| paused(repeat, PauseReason.PASSENGER) || paused(repeat, PauseReason.NO_SHOWS);
	}

	static boolean is(RecurringSeatBookingsRecord repeat, RepeatStatus status) {
		return status.name().equals(repeat.getStatus());
	}

	static boolean paused(RecurringSeatBookingsRecord repeat, PauseReason reason) {
		return reason.name().equals(repeat.getPauseReason());
	}

	static void pause(RecurringSeatBookingsRecord repeat, PauseReason reason) {
		repeat.setStatus(RepeatStatus.PAUSED.name()).setPauseReason(reason.name());
	}

	static void end(RecurringSeatBookingsRecord repeat, EndReason reason) {
		repeat.setStatus(RepeatStatus.ENDED.name()).setPauseReason(null).setEndReason(reason.name());
	}

}
