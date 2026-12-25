package com.condoride.api.geo.application;

import java.util.Optional;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Geometry;

/**
 * The line of a route version, to say how far along the route a vehicle is. Offsets are the same measure as the
 * offsets of the route's stops: the fraction of the line's length in degrees times the route's distance.
 */
public final class RouteLine {

	/** GPS noise: parts of the line this much further away than the nearest one still count as equally near. */
	private static final double TOLERANCE_M = 50;

	private static final double METRES_PER_DEGREE = 111_195;

	private final Coordinate[] points;

	/** Length in degrees from the start to each point. */
	private final double[] lengths;

	private final int distanceM;

	RouteLine(Geometry line, int distanceM) {
		this.points = line.getCoordinates();
		this.lengths = new double[points.length];
		for (int i = 1; i < points.length; i++) {
			lengths[i] = lengths[i - 1] + points[i].distance(points[i - 1]);
		}
		this.distanceM = distanceM;
	}

	/**
	 * Where the point lies on the part of the route between two offsets, or empty when that part is more than
	 * {@code maxDistanceM} away. Where a route passes the same spot twice, the first pass counts: a vehicle that is
	 * still on its way out must not be taken for one that is already coming back.
	 */
	public Optional<Integer> locate(LatLng position, int fromM, int toM, double maxDistanceM) {
		double total = lengths[lengths.length - 1];
		if (total == 0 || distanceM <= 0) {
			return Optional.empty();
		}
		double from = Math.clamp((double) fromM / distanceM, 0, 1) * total;
		double to = Math.clamp((double) toM / distanceM, 0, 1) * total;
		double[] distances = new double[points.length];
		double[] places = new double[points.length];
		double nearest = Double.MAX_VALUE;
		for (int i = 1; i < points.length; i++) {
			distances[i] = Double.MAX_VALUE;
			double length = lengths[i] - lengths[i - 1];
			if (length == 0 || lengths[i] < from || lengths[i - 1] > to) {
				continue;
			}
			double start = Math.max(0, (from - lengths[i - 1]) / length);
			double end = Math.min(1, (to - lengths[i - 1]) / length);
			double t = Math.clamp(fraction(position, points[i - 1], points[i]), start, end);
			distances[i] = metres(position, points[i - 1].x + t * (points[i].x - points[i - 1].x),
					points[i - 1].y + t * (points[i].y - points[i - 1].y));
			places[i] = lengths[i - 1] + t * length;
			nearest = Math.min(nearest, distances[i]);
		}
		if (nearest > maxDistanceM) {
			return Optional.empty();
		}
		double limit = Math.min(nearest + TOLERANCE_M, maxDistanceM);
		int first = 1;
		while (distances[first] > limit) {
			first++;
		}
		int best = first;
		for (int i = first; i < points.length && distances[i] <= limit; i++) {
			best = distances[i] < distances[best] ? i : best;
		}
		return Optional.of((int) Math.round(places[best] / total * distanceM));
	}

	/** The nearest place on the segment, 0 at {@code a} and 1 at {@code b} (outside that range beyond the ends). */
	private static double fraction(LatLng position, Coordinate a, Coordinate b) {
		double shrink = Math.cos(Math.toRadians(position.lat()));
		double dx = (b.x - a.x) * shrink;
		double dy = b.y - a.y;
		return ((position.lng() - a.x) * shrink * dx + (position.lat() - a.y) * dy) / (dx * dx + dy * dy);
	}

	private static double metres(LatLng position, double lng, double lat) {
		double dx = (position.lng() - lng) * Math.cos(Math.toRadians(position.lat()));
		double dy = position.lat() - lat;
		return Math.sqrt(dx * dx + dy * dy) * METRES_PER_DEGREE;
	}

}
