package com.condoride.api.reward.application;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

import com.condoride.api.reward.application.RewardTypes.Period;

/** The {@code period_key} of progress and awards: the first day of the week or month in Addis Ababa, or WHOLE. */
final class Periods {

	private static final String WHOLE = "WHOLE";

	private Periods() {
	}

	static String key(Period period, LocalDate day) {
		return switch (period) {
			case WEEKLY -> monday(day).toString();
			case MONTHLY -> day.withDayOfMonth(1).toString();
			case WHOLE -> WHOLE;
		};
	}

	/** Those a day belongs to, one per kind of period. */
	static List<String> keys(LocalDate day) {
		return List.of(monday(day).toString(), day.withDayOfMonth(1).toString(), WHOLE);
	}

	/** {@code null} for WHOLE. */
	static LocalDate firstDay(String key) {
		return WHOLE.equals(key) ? null : LocalDate.parse(key);
	}

	/** @param endsOn of the programme, or {@code null}. @return {@code null} when no end is known */
	static LocalDate lastDay(Period period, LocalDate day, LocalDate endsOn) {
		LocalDate last = switch (period) {
			case WEEKLY -> monday(day).plusDays(6);
			case MONTHLY -> day.with(TemporalAdjusters.lastDayOfMonth());
			case WHOLE -> endsOn;
		};
		return last != null && endsOn != null && endsOn.isBefore(last) ? endsOn : last;
	}

	private static LocalDate monday(LocalDate day) {
		return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
	}

}
