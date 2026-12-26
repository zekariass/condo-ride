package com.condoride.api.demand.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.demand.domain.Ranking.Entry;
import com.condoride.api.demand.domain.Ranking.Ranked;
import com.condoride.api.demand.domain.Ranking.Weights;
import com.condoride.api.demand.domain.Ranking.Wish;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RankingTest {

	private static final Instant EIGHT = Instant.parse("2027-01-10T05:00:00Z");

	private static final Wish WISH = new Wish(EIGHT, Duration.ofHours(1), 1000);

	private static final Weights WEIGHTS = new Weights(3, 0.25, 0.15, 0.10, 0.15, 0.10, 0.10);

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
			winners.add(Ranking.order(equal, WISH, WEIGHTS, UUID.randomUUID()).getFirst().rideId());
		}
		assertThat(winners).hasSize(3);
	}

	@Test
	void aSearchThatAllowsNoWalkingStillRanks() {
		Entry only = entry(0, 0, 0, 5000, 0);
		assertThat(ids(Ranking.order(List.of(only), new Wish(EIGHT, Duration.ofHours(1), 0), WEIGHTS, UUID.randomUUID())))
			.containsExactly(only.rideId());
	}

	@Test
	void theDriverWhoLeavesOnTimeComesFirstButFewRidesSayLittle() {
		Entry unknown = driven(0, 0);
		Entry reliable = driven(20, 20);
		Entry late = driven(20, 5);
		Entry lateOnce = driven(1, 0);
		assertThat(order(late, unknown, lateOnce, reliable)).containsExactly(reliable.rideId(), unknown.rideId(),
				lateOnce.rideId(), late.rideId());
	}

	@Test
	void theBetterRatedDriverComesFirstButFewRatingsSayLittle() {
		Entry unknown = rated(0, 0);
		Entry liked = rated(40, 200);
		Entry disliked = rated(40, 100);
		Entry dislikedOnce = rated(1, 1);
		assertThat(order(disliked, unknown, dislikedOnce, liked)).containsExactly(liked.rideId(), unknown.rideId(),
				dislikedOnce.rideId(), disliked.rideId());
	}

	@Test
	void leavingOnTimeCountsMoreThanStars() {
		Entry late = new Entry(UUID.randomUUID(), EIGHT, EIGHT, 0, 0, 5000, 100, 40, 100, 500, 0);
		Entry punctual = new Entry(UUID.randomUUID(), EIGHT, EIGHT, 0, 0, 5000, 100, 100, 100, 300, 0);
		assertThat(order(late, punctual)).containsExactly(punctual.rideId(), late.rideId());
	}

	@Test
	void theScoreIsTheShareOfWhatIsPossible() {
		Entry perfect = new Entry(UUID.randomUUID(), EIGHT, EIGHT, 0, 0, 5000, 100_000, 100_000, 100_000, 500_000, 1);
		assertThat(Ranking.order(List.of(perfect), WISH, WEIGHTS, UUID.randomUUID()).getFirst().score())
			.isCloseTo(1, within(0.001));
		// Without history: 8 of 10 rides on time, and 4.5 stars.
		assertThat(Ranking.order(List.of(entry(0, 0, 0, 5000, 1)), WISH, WEIGHTS, UUID.randomUUID()).getFirst().score())
			.isCloseTo((0.85 - 0.01775) / 0.85, within(0.001));
		assertThat(Ranking.order(List.of(entry(60, 1000, 1000, 5000, 0)), WISH, WEIGHTS, UUID.randomUUID())
			.getFirst()
			.score()).isCloseTo((0.15 + 0.08225) / 0.85, within(0.001));
	}

	private static List<UUID> order(Entry... entries) {
		return ids(Ranking.order(List.of(entries), WISH, WEIGHTS, UUID.randomUUID()));
	}

	private static List<UUID> ids(List<Ranked> order) {
		return order.stream().map(Ranked::rideId).toList();
	}

	private static Entry driven(int rides, int onTime) {
		return new Entry(UUID.randomUUID(), EIGHT, EIGHT, 0, 0, 5000, rides, onTime, 0, 0, 0);
	}

	private static Entry rated(int ratings, int stars) {
		return new Entry(UUID.randomUUID(), EIGHT, EIGHT, 0, 0, 5000, 20, 18, ratings, stars, 0);
	}

	private static Entry entry(int minutes, int originWalk, int destinationWalk, long fare, double fill) {
		Instant at = EIGHT.plus(Duration.ofMinutes(minutes));
		return new Entry(UUID.randomUUID(), at, at, originWalk, destinationWalk, fare, 0, 0, 0, 0, fill);
	}

}
