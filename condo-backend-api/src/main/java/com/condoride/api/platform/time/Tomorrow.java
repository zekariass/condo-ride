package com.condoride.api.platform.time;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * The next day in Addis Ababa, as the evening's reminders see it (technical design §16).
 *
 * @param from its first moment
 * @param to its end, excluded
 */
public record Tomorrow(LocalDate date, Instant from, Instant to) {

	/** When the reminders for the next day go out. */
	public static final LocalTime REMINDED_AT = LocalTime.of(19, 0);

	/** The clock may have been set back a little since the job fired. */
	private static final Duration TOLERANCE = Duration.ofMinutes(1);

	/**
	 * Empty before {@link #REMINDED_AT}. So a job that comes only after midnight or the next morning does nothing,
	 * instead of telling people about the day after, many hours too early.
	 */
	public static Optional<Tomorrow> inTheEvening(Instant now) {
		ZonedDateTime local = now.atZone(TimeConfig.ADDIS_ABABA);
		if (local.toLocalTime().isBefore(REMINDED_AT.minus(TOLERANCE))) {
			return Optional.empty();
		}
		LocalDate date = local.toLocalDate().plusDays(1);
		return Optional.of(new Tomorrow(date, date.atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant(),
				date.plusDays(1).atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant()));
	}

}
