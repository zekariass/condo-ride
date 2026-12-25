package com.condoride.api.geo.application;

import java.util.List;

import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;

/**
 * Road routing (technical design §19, W-8). The OSRM adapter answers from the road network; when OSRM is down or
 * slow it falls back to straight lines with a detour factor, labelled {@link Source#STRAIGHT_LINE} so callers can
 * mark distances and times as approximate. Provider DTOs stay in the adapters.
 *
 * <p>Points are WGS 84 (SRID 4326, x = longitude, y = latitude).
 */
public interface RoutingProvider {

	/** The driving route through {@code waypoints} in order (at least two). */
	RoutedPath route(List<Point> waypoints);

	/** Travel times and distances from every source to every destination. */
	TravelMatrix matrix(List<Point> sources, List<Point> destinations);

	enum Source {

		OSRM, STRAIGHT_LINE

	}

	/**
	 * @param geometry the line through all waypoints, SRID 4326
	 * @param legs one leg per consecutive waypoint pair
	 */
	record RoutedPath(LineString geometry, int distanceM, int durationS, List<Leg> legs, Source source) {

		public RoutedPath {
			legs = List.copyOf(legs);
		}

	}

	record Leg(int distanceM, int durationS) {
	}

	/**
	 * {@code durationsS[i][j]} and {@code distancesM[i][j]} from source {@code i} to destination {@code j};
	 * {@code null} where no route was found.
	 */
	record TravelMatrix(List<List<Integer>> durationsS, List<List<Integer>> distancesM, Source source) {
	}

}
