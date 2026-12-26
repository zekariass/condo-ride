package com.condoride.api.passenger.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Days and windows on the clock of Addis Ababa, three hours ahead of UTC. 2027-01-11 is a Monday. */
class SavedRouteTest {

	private static final int MONDAY = 1;

	private static final int WEEKDAYS = 31;

	@Test
	void bothEndsOfTheWindowCount() {
		SavedRoute alert = alert(MONDAY, "07:00", "08:30");
		assertThat(alert.wants(Instant.parse("2027-01-11T03:59:59Z"))).isFalse();
		assertThat(alert.wants(Instant.parse("2027-01-11T04:00:00Z"))).isTrue();
		assertThat(alert.wants(Instant.parse("2027-01-11T05:30:00Z"))).isTrue();
		assertThat(alert.wants(Instant.parse("2027-01-11T05:30:01Z"))).isFalse();
		assertThat(alert.wants(Instant.parse("2027-01-12T05:00:00Z"))).isFalse();
	}

	@Test
	void theDayChangesAtMidnightInAddisAbaba() {
		SavedRoute early = alert(MONDAY, "00:00", "00:30");
		// Still Sunday in UTC.
		assertThat(early.wants(Instant.parse("2027-01-10T21:00:00Z"))).isTrue();
		assertThat(early.wants(Instant.parse("2027-01-10T20:59:59Z"))).isFalse();
		assertThat(early.wants(Instant.parse("2027-01-11T21:00:00Z"))).isFalse();
		SavedRoute late = alert(MONDAY, "23:30", "23:59");
		assertThat(late.wants(Instant.parse("2027-01-11T20:59:00Z"))).isTrue();
		assertThat(late.wants(Instant.parse("2027-01-11T21:00:00Z"))).isFalse();
	}

	@Test
	void theNextDayIsTodayUntilItsWindowIsOver() {
		SavedRoute alert = alert(MONDAY, "07:00", "08:30");
		LocalDate monday = LocalDate.of(2027, 1, 11);
		assertThat(alert.nextDay(Instant.parse("2027-01-10T21:00:00Z"))).isEqualTo(monday);
		assertThat(alert.nextDay(Instant.parse("2027-01-11T05:29:59Z"))).isEqualTo(monday);
		assertThat(alert.nextDay(Instant.parse("2027-01-11T05:30:00Z"))).isEqualTo(monday.plusDays(7));
		// Friday evening in Addis Ababa: the weekend is no day of this alert.
		assertThat(alert(WEEKDAYS, "07:00", "08:30").nextDay(Instant.parse("2027-01-15T18:00:00Z")))
			.isEqualTo(monday.plusDays(7));
	}

	private static SavedRoute alert(int days, String start, String end) {
		return new SavedRoute(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), days,
				LocalTime.parse(start), LocalTime.parse(end), 1, 500, true, Instant.EPOCH, 0);
	}

}
