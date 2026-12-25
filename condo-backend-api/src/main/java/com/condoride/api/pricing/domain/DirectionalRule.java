package com.condoride.api.pricing.domain;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.pricing.domain.FareCalculator.Adjustment;

/**
 * A direction/time price variation. {@code null} criteria match everything.
 *
 * @param daysOfWeek bit 0 = Monday … bit 6 = Sunday
 * @param startTime with {@code endTime}: [start, end) in Addis Ababa; an end before the start runs past midnight and
 * belongs to the day it started on
 * @param priority the highest matching priority wins
 */
public record DirectionalRule(UUID id, UUID routeId, String directionType, UUID communityId, String categoryCode,
		Integer daysOfWeek, LocalTime startTime, LocalTime endTime, Adjustment adjustment, int priority,
		Instant effectiveFrom) {

	/** Rules never add up: the highest priority applies, then the most specific, then the newest. */
	private static final Comparator<DirectionalRule> PRECEDENCE = Comparator.comparingInt(DirectionalRule::priority)
		.thenComparingLong(DirectionalRule::specificity)
		.thenComparing(DirectionalRule::effectiveFrom)
		.thenComparing(DirectionalRule::id);

	public static Optional<DirectionalRule> pick(Collection<DirectionalRule> rules, Trip trip) {
		return rules.stream().filter(rule -> rule.matches(trip)).max(PRECEDENCE);
	}

	boolean matches(Trip trip) {
		return (routeId == null || routeId.equals(trip.routeId()))
				&& (directionType == null || directionType.equals(trip.directionType()))
				&& (communityId == null || communityId.equals(trip.originCommunityId()))
				&& (categoryCode == null || categoryCode.equals(trip.categoryCode())) && matchesTime(trip.pickupAt());
	}

	private boolean matchesTime(Instant pickupAt) {
		ZonedDateTime local = pickupAt.atZone(TimeConfig.ADDIS_ABABA);
		LocalTime time = local.toLocalTime();
		if (startTime == null) {
			return onDay(local);
		}
		if (startTime.isBefore(endTime)) {
			return !time.isBefore(startTime) && time.isBefore(endTime) && onDay(local);
		}
		return (!time.isBefore(startTime) && onDay(local)) || (time.isBefore(endTime) && onDay(local.minusDays(1)));
	}

	private boolean onDay(ZonedDateTime day) {
		return daysOfWeek == null || (daysOfWeek & 1 << (day.getDayOfWeek().getValue() - 1)) != 0;
	}

	private long specificity() {
		return Stream.of(routeId, directionType, communityId, categoryCode, daysOfWeek, startTime)
			.filter(criterion -> criterion != null)
			.count();
	}

	public record Trip(UUID routeId, String directionType, UUID originCommunityId, String categoryCode,
			Instant pickupAt) {
	}

}
