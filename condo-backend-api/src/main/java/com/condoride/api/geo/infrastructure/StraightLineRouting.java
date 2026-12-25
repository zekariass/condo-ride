package com.condoride.api.geo.infrastructure;

import java.util.ArrayList;
import java.util.List;

import com.condoride.api.geo.application.RoutingProvider;
import com.condoride.api.platform.persistence.Geo;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;

/**
 * Degraded routing without a road network: great-circle distance × a detour factor at a fixed average speed.
 * Every answer is labelled {@link Source#STRAIGHT_LINE}; clients show it as approximate.
 */
final class StraightLineRouting implements RoutingProvider {

	private static final double EARTH_RADIUS_M = 6_371_008.8;

	private static final GeometryFactory FACTORY = new GeometryFactory(new PrecisionModel(), Geo.WGS84);

	private final double detourFactor;

	private final double metresPerSecond;

	StraightLineRouting(double detourFactor, double speedKmh) {
		if (detourFactor < 1 || speedKmh <= 0) {
			throw new IllegalArgumentException("detour factor must be >= 1 and speed > 0");
		}
		this.detourFactor = detourFactor;
		this.metresPerSecond = speedKmh * 1000 / 3600;
	}

	@Override
	public RoutedPath route(List<Point> waypoints) {
		requireAtLeastTwo(waypoints);
		List<Leg> legs = new ArrayList<>();
		int distance = 0;
		int duration = 0;
		for (int i = 1; i < waypoints.size(); i++) {
			Leg leg = leg(waypoints.get(i - 1), waypoints.get(i));
			legs.add(leg);
			distance += leg.distanceM();
			duration += leg.durationS();
		}
		Coordinate[] coordinates = waypoints.stream().map(Point::getCoordinate).map(Coordinate::copy)
			.toArray(Coordinate[]::new);
		LineString line = FACTORY.createLineString(coordinates);
		return new RoutedPath(line, distance, duration, legs, Source.STRAIGHT_LINE);
	}

	@Override
	public TravelMatrix matrix(List<Point> sources, List<Point> destinations) {
		List<List<Integer>> durations = new ArrayList<>();
		List<List<Integer>> distances = new ArrayList<>();
		for (Point source : sources) {
			List<Integer> durationRow = new ArrayList<>();
			List<Integer> distanceRow = new ArrayList<>();
			for (Point destination : destinations) {
				Leg leg = leg(source, destination);
				durationRow.add(leg.durationS());
				distanceRow.add(leg.distanceM());
			}
			durations.add(List.copyOf(durationRow));
			distances.add(List.copyOf(distanceRow));
		}
		return new TravelMatrix(List.copyOf(durations), List.copyOf(distances), Source.STRAIGHT_LINE);
	}

	private Leg leg(Point from, Point to) {
		double metres = haversineMetres(from, to) * detourFactor;
		return new Leg((int) Math.round(metres), (int) Math.round(metres / metresPerSecond));
	}

	static double haversineMetres(Point from, Point to) {
		double lat1 = Math.toRadians(from.getY());
		double lat2 = Math.toRadians(to.getY());
		double dLat = lat2 - lat1;
		double dLng = Math.toRadians(to.getX() - from.getX());
		double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
				+ Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLng / 2) * Math.sin(dLng / 2);
		return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(a)));
	}

	static void requireAtLeastTwo(List<Point> waypoints) {
		if (waypoints == null || waypoints.size() < 2) {
			throw new IllegalArgumentException("a route needs at least two waypoints");
		}
	}

}
