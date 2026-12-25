package com.condoride.api.demand.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Best match first (technical design §9.5), with the factors that have data so far: time, both walks, fare and
 * occupancy. Route fit is the same for every result, and there is no reliability history yet.
 */
public final class Ranking {

	private Ranking() {
	}

	/** Equal scores: the earlier departure, then an order that differs per search, so that no driver is always first. */
	public static List<UUID> order(Collection<Entry> entries, Wish wish, Weights weights, UUID seed) {
		long cheapest = entries.stream().mapToLong(Entry::fareMinor).min().orElse(0);
		long dearest = entries.stream().mapToLong(Entry::fareMinor).max().orElse(0);
		Map<UUID, Long> scores = new HashMap<>();
		for (Entry entry : entries) {
			double score = weights.time() * timeFit(entry.at(), wish)
					+ weights.originWalk() * walkFit(entry.originWalkM(), wish.maxWalkM())
					+ weights.destinationWalk() * walkFit(entry.destinationWalkM(), wish.maxWalkM())
					+ weights.fare() * (dearest == cheapest ? 1
							: (double) (dearest - entry.fareMinor()) / (dearest - cheapest))
					+ weights.fill() * Math.clamp(entry.fill(), 0, 1);
			// Whole units, so that rounding noise does not decide between equal rides.
			scores.put(entry.rideId(), Math.round(score * 1_000_000));
		}
		return entries.stream()
			.sorted(Comparator.comparingLong((Entry entry) -> scores.get(entry.rideId()))
				.reversed()
				.thenComparing(Entry::departureAt)
				.thenComparingLong(entry -> shuffled(entry.rideId(), seed))
				.thenComparing(Entry::rideId))
			.map(Entry::rideId)
			.toList();
	}

	private static double timeFit(Instant at, Wish wish) {
		double distance = Duration.between(wish.target(), at).abs().toMillis();
		return 1 - Math.min(distance / wish.halfWindow().toMillis(), 1);
	}

	private static double walkFit(int walkM, int maxWalkM) {
		return walkM == 0 ? 1 : 1 - Math.min((double) walkM / maxWalkM, 1);
	}

	private static long shuffled(UUID rideId, UUID seed) {
		return (rideId.getLeastSignificantBits() ^ seed.getLeastSignificantBits()) * 0x9E3779B97F4A7C15L;
	}

	/**
	 * @param at the time compared with the wish: pickup, or drop-off for "arrive by"
	 * @param fill 0…1, how close the ride is to its minimum, or how full it is
	 */
	public record Entry(UUID rideId, Instant departureAt, Instant at, int originWalkM, int destinationWalkM,
			long fareMinor, double fill) {
	}

	/** @param halfWindow half the passenger's time window, more than zero */
	public record Wish(Instant target, Duration halfWindow, int maxWalkM) {
	}

	/** @param version stored with every search; raise it when a weight changes */
	public record Weights(int version, double time, double originWalk, double destinationWalk, double fare,
			double fill) {

		public Weights {
			if (Math.min(Math.min(Math.min(time, originWalk), Math.min(destinationWalk, fare)), fill) < 0) {
				throw new IllegalArgumentException("ranking weights must not be negative");
			}
		}

	}

}
