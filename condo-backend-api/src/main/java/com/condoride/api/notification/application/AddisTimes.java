package com.condoride.api.notification.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZonedDateTime;
import java.time.temporal.JulianFields;

import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.platform.time.TimeConfig;

/**
 * Day and time in Addis Ababa as the app writes them ({@code condo-mobile/src/lib/format.ts}), without the year. With
 * the Ethiopian clock the international time follows in brackets, so that nobody misses a ride (product requirements
 * §8.2): {@code Mon 28 Dec, 07:30}, {@code ሰኞ ታኅሣሥ 19፣ ጠዋት 1:30 (07:30)}.
 */
final class AddisTimes {

	private static final String[] WEEKDAYS_EN = { "Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun" };

	private static final String[] WEEKDAYS_AM = { "ሰኞ", "ማክሰኞ", "ረቡዕ", "ሐሙስ", "ዓርብ", "ቅዳሜ", "እሑድ" };

	private static final String[] MONTHS_EN = { "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct",
			"Nov", "Dec" };

	private static final String[] MONTHS_AM = { "ጃንዩወሪ", "ፌብሩወሪ", "ማርች", "ኤፕሪል", "ሜይ", "ጁን", "ጁላይ", "ኦገስት",
			"ሴፕቴምበር", "ኦክቶበር", "ኖቬምበር", "ዲሴምበር" };

	private static final String[] ETHIOPIAN_MONTHS_EN = { "Meskerem", "Tikimt", "Hidar", "Tahsas", "Tir", "Yekatit",
			"Megabit", "Miyazya", "Ginbot", "Sene", "Hamle", "Nehase", "Pagume" };

	private static final String[] ETHIOPIAN_MONTHS_AM = { "መስከረም", "ጥቅምት", "ኅዳር", "ታኅሣሥ", "ጥር", "የካቲት", "መጋቢት",
			"ሚያዝያ", "ግንቦት", "ሰኔ", "ሐምሌ", "ነሐሴ", "ጳጉሜን" };

	/** Night, morning, afternoon and evening: six hours each, from midnight. */
	private static final String[] PERIODS_EN = { "night", "morning", "afternoon", "evening" };

	private static final String[] PERIODS_AM = { "ሌሊት", "ጠዋት", "ከሰዓት", "ማታ" };

	/** Julian day number of the start of the Ethiopian calendar (Amete Mihret). */
	private static final long ETHIOPIAN_EPOCH = 1_723_856;

	private AddisTimes() {
	}

	static String dayAndTime(Instant instant, Recipient reader) {
		boolean am = reader.language().equals("am");
		ZonedDateTime local = instant.atZone(TimeConfig.ADDIS_ABABA);
		String weekday = (am ? WEEKDAYS_AM : WEEKDAYS_EN)[local.getDayOfWeek().getValue() - 1];
		int day = local.getDayOfMonth();
		String month = (am ? MONTHS_AM : MONTHS_EN)[local.getMonthValue() - 1];
		if (reader.ethiopianCalendar()) {
			int dayOfYear = ethiopianDayOfYear(local.toLocalDate());
			day = dayOfYear % 30 + 1;
			month = (am ? ETHIOPIAN_MONTHS_AM : ETHIOPIAN_MONTHS_EN)[dayOfYear / 30];
		}
		return am ? weekday + " " + month + " " + day + "፣ " + time(local, reader)
				: weekday + " " + day + " " + month + ", " + time(local, reader);
	}

	private static String time(ZonedDateTime local, Recipient reader) {
		String international = "%02d:%02d".formatted(local.getHour(), local.getMinute());
		if (!reader.ethiopianClock()) {
			return international;
		}
		int hour = (local.getHour() + 6) % 12;
		String time = "%d:%02d".formatted(hour == 0 ? 12 : hour, local.getMinute());
		int period = local.getHour() / 6;
		return (reader.language().equals("am") ? PERIODS_AM[period] + " " + time : time + " " + PERIODS_EN[period]) + " ("
				+ international + ")";
	}

	/** From 0; 12 months of 30 days and the days that are left. */
	private static int ethiopianDayOfYear(LocalDate date) {
		long inCycle = Math.floorMod(date.getLong(JulianFields.JULIAN_DAY) - ETHIOPIAN_EPOCH, 1461L);
		return (int) (inCycle % 365 + 365 * (inCycle / 1460));
	}

}
