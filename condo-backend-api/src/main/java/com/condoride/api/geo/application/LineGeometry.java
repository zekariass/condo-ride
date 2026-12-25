package com.condoride.api.geo.application;

import java.util.Arrays;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import org.locationtech.jts.geom.Geometry;

/** A GeoJSON LineString: {@code {"type": "LineString", "coordinates": [[lng, lat], ...]}}. */
@Schema(description = "GeoJSON LineString; coordinates are [lng, lat] pairs")
public record LineGeometry(@Schema(allowableValues = "LineString") String type, List<List<Double>> coordinates) {

	public static LineGeometry of(Geometry line) {
		List<List<Double>> coordinates = Arrays.stream(line.getCoordinates())
			.map(c -> List.of(round(c.getX()), round(c.getY())))
			.toList();
		return new LineGeometry("LineString", coordinates);
	}

	private static double round(double value) {
		return Math.round(value * 1e6) / 1e6;
	}

}
