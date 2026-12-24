package com.condoride.api.platform.persistence;

import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;

/** WGS 84 geometry helpers. JTS coordinates are (x = longitude, y = latitude). */
public final class Geo {

	public static final int WGS84 = 4326;

	private static final GeometryFactory FACTORY = new GeometryFactory(new PrecisionModel(), WGS84);

	private Geo() {
	}

	public static Point point(double latitude, double longitude) {
		if (latitude < -90 || latitude > 90 || longitude < -180 || longitude > 180) {
			throw new IllegalArgumentException("coordinates out of range");
		}
		return FACTORY.createPoint(new Coordinate(longitude, latitude));
	}

	/** {@code latLngPairs} = lat1, lng1, lat2, lng2, … */
	public static LineString line(double... latLngPairs) {
		if (latLngPairs.length < 4 || latLngPairs.length % 2 != 0) {
			throw new IllegalArgumentException("a line needs at least two lat/lng pairs");
		}
		Coordinate[] coordinates = new Coordinate[latLngPairs.length / 2];
		for (int i = 0; i < coordinates.length; i++) {
			coordinates[i] = new Coordinate(latLngPairs[2 * i + 1], latLngPairs[2 * i]);
		}
		return FACTORY.createLineString(coordinates);
	}

}
