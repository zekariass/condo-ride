package com.condoride.api.demand.application;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.demand.application.SearchCommands.Semantics;
import com.condoride.api.demand.application.SearchCommands.Window;
import com.condoride.api.ride.application.Punctuality.Tally;

/**
 * What speaks for and against a result, compared with what was asked for and with the other results (API specification
 * §3.2, §3.3). The codes are part of the contract; clients ignore the ones they do not know.
 */
final class Explanations {

	private static final int MOST_TRADE_OFFS = 3;

	private static final int NOTABLE_MINUTES = 5;

	private static final int NOTABLE_WALK = 300;

	private static final int ENOUGH_RIDES = 10;

	private final Window window;

	private final int seats;

	private final Map<UUID, Tally> starts;

	private final UUID bestRideId;

	private final long lowestFare;

	private final long highestFare;

	private final int leastWalk;

	/**
	 * @param all every result of the search, not only the page
	 * @param starts by driver id
	 * @param bestRideId the first of several results, else {@code null}
	 */
	Explanations(Window window, int seats, Collection<Match> all, Map<UUID, Tally> starts, UUID bestRideId) {
		this.window = window;
		this.seats = seats;
		this.starts = starts;
		this.bestRideId = bestRideId;
		this.lowestFare = all.stream().mapToLong(Match::fareMinor).min().orElse(0);
		this.highestFare = all.stream().mapToLong(Match::fareMinor).max().orElse(0);
		this.leastWalk = all.stream().mapToInt(Match::originWalk).min().orElse(0);
	}

	/** Those of Browse. */
	List<String> reasons(Match match) {
		List<String> reasons = new ArrayList<>();
		reasons.add(window.semantics() == Semantics.ARRIVE_BY ? "ARRIVES_IN_WINDOW" : "PICKUP_IN_WINDOW");
		if (match.originWalk() > 0) {
			reasons.add(walk(match));
		}
		if (lowestFare < highestFare && match.fareMinor() == lowestFare) {
			reasons.add("CHEAPEST");
		}
		if (match.fillsMinimum(seats)) {
			reasons.add("FILLS_MINIMUM");
		}
		return List.copyOf(reasons);
	}

	/** Those of Smart search. A walk that is a trade-off is no reason. */
	List<String> allReasons(Match match) {
		List<String> reasons = new ArrayList<>(reasons(match));
		if (longWalk(match)) {
			reasons.remove(walk(match));
		}
		if (match.ride().id().equals(bestRideId)) {
			reasons.addFirst("BEST_MATCH");
		}
		Tally tally = starts.getOrDefault(match.ride().driverId(), Tally.NONE);
		if (tally.completed() >= ENOUGH_RIDES && tally.onTime() * 10 >= tally.completed() * 9) {
			reasons.add("RELIABLE_DRIVER");
		}
		return List.copyOf(reasons);
	}

	List<String> tradeOffs(Match match) {
		List<String> tradeOffs = new ArrayList<>();
		addTime(match, tradeOffs);
		if (longWalk(match)) {
			tradeOffs.add(walk(match));
		}
		if (match.fareMinor() > lowestFare) {
			tradeOffs.add("COSTS_" + (match.fareMinor() - lowestFare) + "_MORE");
		}
		if (match.lacksPassengers()) {
			tradeOffs.add("ONLY_WITH_" + match.ride().minimumPassengers() + "_RIDERS");
		}
		if (match.offered().onTheWay()) {
			tradeOffs.add("NEEDS_DRIVER_APPROVAL");
		}
		return List.copyOf(tradeOffs.subList(0, Math.min(tradeOffs.size(), MOST_TRADE_OFFS)));
	}

	private void addTime(Match match, List<String> tradeOffs) {
		boolean arriveBy = window.semantics() == Semantics.ARRIVE_BY;
		Instant at = arriveBy ? match.offered().dropoffAt() : match.offered().pickupAt();
		Duration later = Duration.between(RideMatcher.target(window), at);
		long minutes = later.abs().toMinutes();
		if (minutes >= NOTABLE_MINUTES) {
			tradeOffs.add((arriveBy ? "ARRIVES_" : "LEAVES_") + minutes + "_MIN_"
					+ (later.isNegative() ? "EARLIER" : "LATER"));
		}
	}

	private boolean longWalk(Match match) {
		return match.originWalk() >= NOTABLE_WALK && match.originWalk() > leastWalk;
	}

	private static String walk(Match match) {
		return "WALK_" + match.originWalk() + "M";
	}

}
