package com.condoride.api.booking.application;

/** Small value lists of repeating seat bookings (API specification §3.14). */
public final class RepeatTypes {

	private RepeatTypes() {
	}

	/** ENDED is final. */
	public enum RepeatStatus {

		ACTIVE, PAUSED, ENDED

	}

	/** TIME_CHANGED and FARE_CHANGED: the passenger has to agree again. */
	public enum PauseReason {

		PASSENGER, NO_SHOWS, TIME_CHANGED, FARE_CHANGED

	}

	/** EXPIRED: its last day, or that of the schedule, is over. */
	public enum EndReason {

		PASSENGER, DRIVER, EXPIRED

	}

	/** OPEN: would be, or is about to be, booked. */
	public enum DayState {

		BOOKED, OPEN, SKIPPED, MISSED

	}

	/** OTHER_TIME: published before the driver changed the time of the schedule. */
	public enum MissReason {

		FULL, OVERLAPPING_BOOKING, CASH_NOT_AVAILABLE, OTHER_TIME, NOT_AVAILABLE

	}

}
