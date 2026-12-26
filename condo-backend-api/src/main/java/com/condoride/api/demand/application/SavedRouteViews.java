package com.condoride.api.demand.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/** Saved routes as their owner sees them (API specification §3.4). */
public final class SavedRouteViews {

	private SavedRouteViews() {
	}

	/**
	 * @param daysOfWeek bit 0 = Monday … bit 6 = Sunday
	 * @param windowStart {@code HH:mm} in Addis Ababa, like {@code windowEnd}
	 * @param nextRides only when read, and only while alerts are on
	 */
	@Schema(name = "SavedRoute")
	public record SavedRouteView(UUID id, SavedRouteEnd origin, SavedRouteEnd destination, int daysOfWeek,
			String windowStart, String windowEnd, int seats, int maxWalkMeters, boolean alertsEnabled,
			@Schema(nullable = true) NextRides nextRides, Instant createdAt, int version) {
	}

	@Schema(name = "SavedRouteEnd")
	public record SavedRouteEnd(UUID placeId, String nameEn, String nameAm) {
	}

	/** @param count rides that can be booked on {@code day}, the next day of the alert that is not over */
	@Schema(name = "SavedRouteNextRides")
	public record NextRides(int count, LocalDate day) {
	}

}
