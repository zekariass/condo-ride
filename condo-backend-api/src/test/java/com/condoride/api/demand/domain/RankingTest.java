package com.condoride.api.demand.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.demand.domain.Ranking.Entry;
import com.condoride.api.demand.domain.Ranking.Weights;
import com.condoride.api.demand.domain.Ranking.Wish;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RankingTest {

	private static final Instant EIGHT = Instant.parse("2027-01-10T05:00:00Z");

	private static final Wish WISH = new Wish(EIGHT, Duration.ofHours(1), 1000);

	private static final Weights WEIGHTS = new Weights(1, 0.25, 0.15, 0.10, 0.15, 0.10);

	@Test
	void theOneFactorThatDiffersDecides() {
		Entry base = entry(0, 200, 200, 5000, 0);
		assertThat(order(base, entry(-20, 200, 200, 5000, 0))).first().isEqualTo(base.rideId());
		assertThat(order(entry(0, 600, 200, 5000, 0), base)).first().isEqualTo(base.rideId());
		assertThat(order(entry(0, 200, 600, 5000, 0), base)).first().isEqualTo(base.rideId());
		assertThat(order(entry(0, 200, 200, 6000, 0), base)).first().isEqualTo(base.rideId());
		Entry filling = entry(0, 200, 200, 5000, 0.5);
		assertThat(order(base, filling)).first().isEqualTo(filling.rideId());
	}

	@Test
	void equalScoresGoToTheEarlierDeparture() {
		Entry early = entry(-10, 0, 0, 5000, 0);
		Entry late = entry(10, 0, 0, 5000, 0);
		assertThat(order(late, early)).containsExactly(early.rideId(), late.rideId());
	}

	@Test
	void equalRidesTakeTurnsBetweenSearchesButNotWithinOne() {
		List<Entry> equal = List.of(entry(0, 0, 0, 5000, 0), entry(0, 0, 0, 5000, 0), entry(0, 0, 0, 5000, 0));
		UUID seed = UUID.randomUUID();
		assertThat(Ranking.order(equal, WISH, WEIGHTS, seed))
			.isEqualTo(Ranking.order(equal.reversed(), WISH, WEIGHTS, seed));
		Set<UUID> winners = new HashSet<>();
		for (int i = 0; i < 200; i++) {
			winners.add(Ranking.order(equal, WISH, WEIGHTS, UUID.randomUUID()).getFirst());
		}
		assertThat(winners).hasSize(3);
	}

	@Test
	void aSearchThatAllowsNoWalkingStillRanks() {
		Entry only = entry(0, 0, 0, 5000, 0);
		assertThat(Ranking.order(List.of(only), new Wish(EIGHT, Duration.ofHours(1), 0), WEIGHTS, UUID.randomUUID()))
			.containsExactly(only.rideId());
	}

	private static List<UUID> order(Entry... entries) {
		return Ranking.order(List.of(entries), WISH, WEIGHTS, UUID.randomUUID());
	}

	private static Entry entry(int minutes, int originWalk, int destinationWalk, long fare, double fill) {
		Instant at = EIGHT.plus(Duration.ofMinutes(minutes));
		return new Entry(UUID.randomUUID(), at, at, originWalk, destinationWalk, fare, fill);
	}

}
