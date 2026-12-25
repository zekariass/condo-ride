package com.condoride.api.pricing.domain;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.pricing.domain.DirectionalRule.Trip;
import com.condoride.api.pricing.domain.FareCalculator.Adjustment;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Which directional rule applies: criteria, Addis Ababa days and times, precedence. */
class DirectionalRuleTest {

	private static final UUID ROUTE = UUID.randomUUID();

	private static final UUID COMMUNITY = UUID.randomUUID();

	private static final int FRIDAY = 1 << 4;

	@Test
	void timesAreAddisAbabaTimesWithTheEndExcluded() {
		DirectionalRule rule = rule(null, null, null, "16:00", "18:00", 100);
		assertThat(rule.matches(trip("2026-12-25T15:59:59"))).isFalse();
		assertThat(rule.matches(trip("2026-12-25T16:00:00"))).isTrue();
		assertThat(rule.matches(trip("2026-12-25T17:59:59"))).isTrue();
		assertThat(rule.matches(trip("2026-12-25T18:00:00"))).isFalse();
	}

	@Test
	void aWindowPastMidnightBelongsToTheDayItStartedOn() {
		// 2026-12-25 is a Friday.
		DirectionalRule rule = rule(null, null, FRIDAY, "22:00", "02:00", 100);
		assertThat(rule.matches(trip("2026-12-25T22:00:00"))).isTrue();
		assertThat(rule.matches(trip("2026-12-26T01:59:59"))).isTrue();
		assertThat(rule.matches(trip("2026-12-26T02:00:00"))).isFalse();
		assertThat(rule.matches(trip("2026-12-25T01:00:00"))).isFalse();
		assertThat(rule.matches(trip("2026-12-26T22:30:00"))).isFalse();
	}

	@Test
	void theDayIsTheAddisAbabaDayNotTheUtcDay() {
		DirectionalRule rule = rule(null, null, FRIDAY, null, null, 100);
		assertThat(rule.matches(trip("2026-12-25T01:00:00"))).isTrue();
		assertThat(rule.matches(trip("2026-12-26T01:00:00"))).isFalse();
	}

	@Test
	void everyCriterionMustFitAndAbsentOnesFitEverything() {
		Trip trip = trip("2026-12-25T08:00:00");
		assertThat(rule(null, null, null, null, null, 100).matches(trip)).isTrue();
		assertThat(rule(ROUTE, "RETURN", null, null, null, 100).matches(trip)).isTrue();
		assertThat(rule(UUID.randomUUID(), null, null, null, null, 100).matches(trip)).isFalse();
		assertThat(rule(null, "OUTBOUND", null, null, null, 100).matches(trip)).isFalse();
	}

	@Test
	void oneRuleAppliesByPriorityThenDetail() {
		Trip trip = trip("2026-12-25T08:00:00");
		DirectionalRule general = rule(null, null, null, null, null, 100);
		DirectionalRule detailed = rule(ROUTE, "RETURN", null, null, null, 100);
		DirectionalRule urgent = rule(null, null, null, null, null, 200);
		assertThat(DirectionalRule.pick(List.of(detailed, general), trip)).contains(detailed);
		assertThat(DirectionalRule.pick(List.of(general, detailed, urgent), trip)).contains(urgent);
		assertThat(DirectionalRule.pick(List.of(rule(null, "OTHER", null, null, null, 100)), trip)).isEmpty();
	}

	private static Trip trip(String addisTime) {
		return new Trip(ROUTE, "RETURN", COMMUNITY, "CAR",
				LocalDateTime.parse(addisTime).atZone(TimeConfig.ADDIS_ABABA).toInstant());
	}

	private static DirectionalRule rule(UUID route, String direction, Integer days, String start, String end,
			int priority) {
		return new DirectionalRule(UUID.randomUUID(), route, direction, null, null, days,
				start == null ? null : LocalTime.parse(start), end == null ? null : LocalTime.parse(end),
				new Adjustment(-1000, 0, null, null), priority, Instant.EPOCH);
	}

}
