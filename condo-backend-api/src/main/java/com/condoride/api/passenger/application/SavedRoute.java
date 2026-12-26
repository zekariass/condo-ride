package com.condoride.api.passenger.application;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.stream.Stream;

import com.condoride.api.platform.time.TimeConfig;

/**
 * A way a passenger travels, with days and a time of day; with {@code alertsEnabled} it is a route alert.
 *
 * @param daysOfWeek bit 0 = Monday … bit 6 = Sunday
 * @param windowStart the clock in Addis Ababa, included like {@code windowEnd}, which is later on the same day
 */
public record SavedRoute(UUID id, UUID userId, UUID originPlaceId, UUID destinationPlaceId, int daysOfWeek,
		LocalTime windowStart, LocalTime windowEnd, int seats, int maxWalkMeters, boolean alertsEnabled,
		Instant createdAt, int version) {

	/** Whether a pickup at this moment is on one of the days and within the window. */
	public boolean wants(Instant pickupAt) {
		LocalDate day = LocalDate.ofInstant(pickupAt, TimeConfig.ADDIS_ABABA);
		return on(day) && !pickupAt.isBefore(start(day)) && !pickupAt.isAfter(end(day));
	}

	/** Today if its window is not over yet, or the next chosen day: at most 7 days ahead. */
	public LocalDate nextDay(Instant now) {
		LocalDate today = LocalDate.ofInstant(now, TimeConfig.ADDIS_ABABA);
		return Stream.iterate(today, day -> day.plusDays(1))
			.filter(day -> on(day) && end(day).isAfter(now))
			.findFirst()
			.orElseThrow();
	}

	public Instant start(LocalDate day) {
		return day.atTime(windowStart).atZone(TimeConfig.ADDIS_ABABA).toInstant();
	}

	public Instant end(LocalDate day) {
		return day.atTime(windowEnd).atZone(TimeConfig.ADDIS_ABABA).toInstant();
	}

	/** Whether the weekday is one of the chosen ones. */
	public boolean on(LocalDate day) {
		return (daysOfWeek & bit(day)) != 0;
	}

	/** The bit of the weekday in {@link #daysOfWeek}. */
	public static int bit(LocalDate day) {
		return 1 << (day.getDayOfWeek().getValue() - 1);
	}

}
