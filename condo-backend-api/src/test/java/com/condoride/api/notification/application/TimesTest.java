package com.condoride.api.notification.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.condoride.api.notification.application.Recipients.Recipient;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** How times are written, and when phones are left alone. Addis Ababa is three hours ahead of UTC. */
class TimesTest {

	private final QuietHours quiet = new QuietHours(properties());

	static NotificationProperties properties() {
		return new NotificationProperties(false, Duration.ofMinutes(2),
				List.of(Duration.ofSeconds(10), Duration.ofSeconds(30), Duration.ofMinutes(2), Duration.ofMinutes(10)),
				Duration.ofDays(7), LocalTime.of(21, 30), LocalTime.of(5, 30), LocalTime.of(8, 0), 5, 1,
				new Limit(1000, Duration.ofHours(1)), Duration.ofMinutes(15), Duration.ofHours(2), Duration.ofDays(365));
	}

	private static String write(String instant, String language, boolean clock, boolean calendar) {
		return AddisTimes.dayAndTime(Instant.parse(instant),
				new Recipient(UUID.randomUUID(), "", language, clock, calendar, List.of()));
	}

	@Test
	void writesBothClocksAndCalendars() {
		assertThat(write("2026-12-28T04:30:00Z", "en", false, false)).isEqualTo("Mon 28 Dec, 07:30");
		assertThat(write("2026-12-28T04:30:00Z", "en", true, true)).isEqualTo("Mon 19 Tahsas, 1:30 morning (07:30)");
		assertThat(write("2026-12-28T04:30:00Z", "am", false, false)).isEqualTo("ሰኞ ዲሴምበር 28፣ 07:30");
		assertThat(write("2026-12-28T04:30:00Z", "am", true, true)).isEqualTo("ሰኞ ታኅሣሥ 19፣ ጠዋት 1:30 (07:30)");
	}

	@Test
	void theDayIsTheOneInAddisAbaba() {
		assertThat(write("2026-12-27T21:05:00Z", "en", true, false)).isEqualTo("Mon 28 Dec, 6:05 night (00:05)");
		assertThat(write("2026-12-28T03:00:00Z", "en", true, false)).isEqualTo("Mon 28 Dec, 12:00 morning (06:00)");
		assertThat(write("2026-12-28T09:15:00Z", "en", true, false)).isEqualTo("Mon 28 Dec, 6:15 afternoon (12:15)");
		assertThat(write("2026-12-28T15:00:00Z", "en", true, false)).isEqualTo("Mon 28 Dec, 12:00 evening (18:00)");
	}

	/** New year is a day later before a Gregorian leap year, after a Pagume of six days. */
	@Test
	void theEthiopianYearTurns() {
		assertThat(write("2026-09-10T09:00:00Z", "en", false, true)).startsWith("Thu 5 Pagume");
		assertThat(write("2026-09-11T09:00:00Z", "en", false, true)).startsWith("Fri 1 Meskerem");
		assertThat(write("2027-09-11T09:00:00Z", "en", false, true)).startsWith("Sat 6 Pagume");
		assertThat(write("2027-09-12T09:00:00Z", "en", false, true)).startsWith("Sun 1 Meskerem");
	}

	@Test
	void routeAlertsWaitForTheMorning() {
		Instant morning = Instant.parse("2026-12-29T02:30:00Z");
		for (String night : List.of("2026-12-28T18:30:00Z", "2026-12-28T23:00:00Z", "2026-12-29T02:29:59Z")) {
			Instant now = Instant.parse(night);
			assertThat(quiet.firstAttempt(NoticeType.ROUTE_ALERT_MATCHED, now, null)).isEqualTo(morning);
			assertThat(quiet.firstAttempt(NoticeType.DOCUMENT_EXPIRING, now, null)).isEqualTo(morning);
			assertThat(quiet.firstAttempt(NoticeType.DOCUMENT_EXPIRED, now, null)).isEqualTo(morning);
			assertThat(quiet.firstAttempt(NoticeType.ROUTE_ALERT_MATCHED, now, Instant.parse("2026-12-29T05:00:00Z")))
				.isEqualTo(morning);
			assertThat(quiet.firstAttempt(NoticeType.ROUTE_ALERT_MATCHED, now, Instant.parse("2026-12-29T04:59:00Z")))
				.as("a ride before eight").isEqualTo(now);
			assertThat(quiet.firstAttempt(NoticeType.RIDE_CANCELLED, now, null)).isEqualTo(now);
			assertThat(quiet.firstAttempt(NoticeType.DRIVER_SUSPENDED, now, null)).isEqualTo(now);
		}
		for (String day : List.of("2026-12-28T18:29:59Z", "2026-12-29T02:30:00Z", "2026-12-29T09:00:00Z")) {
			Instant now = Instant.parse(day);
			assertThat(quiet.firstAttempt(NoticeType.ROUTE_ALERT_MATCHED, now, null)).isEqualTo(now);
		}
	}

	@Test
	void whatIsLateFromTheEveningWaitsToo() {
		Instant night = Instant.parse("2026-12-28T19:00:00Z");
		Instant evening = Instant.parse("2026-12-28T18:00:00Z");
		Instant noon = Instant.parse("2026-12-29T09:00:00Z");
		assertThat(quiet.postponed(NoticeType.ROUTE_ALERT_MATCHED, night, evening, noon))
			.isEqualTo(Instant.parse("2026-12-29T02:30:00Z"));
		assertThat(quiet.postponed(NoticeType.ROUTE_ALERT_MATCHED, night, evening, Instant.parse("2026-12-29T04:00:00Z")))
			.as("useless later in the morning").isNull();
		assertThat(quiet.postponed(NoticeType.ROUTE_ALERT_MATCHED, night, night.minusSeconds(60), noon))
			.as("judged during the night").isNull();
		assertThat(quiet.postponed(NoticeType.JOIN_REQUESTED, night, evening, noon)).isNull();
		assertThat(quiet.postponed(NoticeType.ROUTE_ALERT_MATCHED, noon, evening, noon.plusSeconds(60))).isNull();
	}

}
