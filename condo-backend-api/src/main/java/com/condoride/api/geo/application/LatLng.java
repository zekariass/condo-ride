package com.condoride.api.geo.application;

import com.condoride.api.platform.persistence.Geo;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.Point;

/** A WGS 84 point as sent and received by the API: {@code {"lat": 9.02, "lng": 38.80}}. */
@Schema(description = "WGS 84 point")
public record LatLng(@DecimalMin("-90") @DecimalMax("90") double lat,
		@DecimalMin("-180") @DecimalMax("180") double lng) {

	public static LatLng of(Geometry point) {
		Point p = (Point) point;
		return new LatLng(round(p.getY()), round(p.getX()));
	}

	public Point toPoint() {
		return Geo.point(lat, lng);
	}

	/** 7 decimals is about 1 cm; anything finer is noise from the float round trip. */
	private static double round(double value) {
		return Math.round(value * 1e7) / 1e7;
	}

}
