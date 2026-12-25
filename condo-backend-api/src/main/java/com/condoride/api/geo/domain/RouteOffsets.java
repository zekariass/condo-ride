package com.condoride.api.geo.domain;

import java.util.ArrayList;
import java.util.List;

/**
 * Offsets of the ordered route locations along a route version (database design §6): metres from the fraction of
 * the line where each location lies, seconds from the routed leg durations or, without them, in proportion to the
 * distance. Offsets never decrease along the route.
 */
public final class RouteOffsets {

	private RouteOffsets() {
	}

	/**
	 * @param fractions where each location lies on the line (0…1), in route order; must not decrease
	 * @param legDurationsS one duration per consecutive location pair, or empty to use proportional times
	 */
	public static List<Offset> compute(List<Double> fractions, int distanceM, int durationS, List<Integer> legDurationsS) {
		boolean useLegs = legDurationsS.size() == fractions.size() - 1;
		List<Offset> offsets = new ArrayList<>(fractions.size());
		int previousMetres = 0;
		int previousSeconds = 0;
		int legSeconds = 0;
		for (int i = 0; i < fractions.size(); i++) {
			double fraction = Math.clamp(fractions.get(i), 0.0, 1.0);
			int metres = Math.max(previousMetres, (int) Math.round(fraction * distanceM));
			int seconds;
			if (useLegs) {
				if (i > 0) {
					legSeconds += Math.max(0, legDurationsS.get(i - 1));
				}
				seconds = legSeconds;
			}
			else {
				seconds = (int) Math.round(fraction * durationS);
			}
			// Rounded leg durations can add up to a second more than the rounded total.
			seconds = Math.max(previousSeconds, Math.min(seconds, durationS));
			offsets.add(new Offset(metres, seconds));
			previousMetres = metres;
			previousSeconds = seconds;
		}
		return List.copyOf(offsets);
	}

	public record Offset(int metres, int seconds) {
	}

}
