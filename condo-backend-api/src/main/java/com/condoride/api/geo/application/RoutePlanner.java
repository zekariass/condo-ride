package com.condoride.api.geo.application;

import java.util.List;

import com.condoride.api.geo.application.RoutingProvider.Leg;
import com.condoride.api.geo.application.RoutingProvider.RoutedPath;
import com.condoride.api.geo.application.RoutingProvider.Source;
import com.condoride.api.geo.domain.RouteOffsets;
import com.condoride.api.geo.domain.RouteOffsets.Offset;
import com.condoride.api.geo.infrastructure.RouteStore;
import org.locationtech.jts.geom.Point;

import org.springframework.stereotype.Component;

/**
 * Turns ordered places into a route line with offsets: asks the {@link RoutingProvider} for the line, locates each
 * place on it with {@code ST_LineLocatePoint} ({@code offset_m = fraction × distance_m}), and takes typical times
 * from the OSRM leg durations, or in proportion to the distance when the straight-line fallback answered.
 */
@Component
class RoutePlanner {

	private final RoutingProvider routing;

	private final RouteStore routes;

	RoutePlanner(RoutingProvider routing, RouteStore routes) {
		this.routing = routing;
		this.routes = routes;
	}

	Plan plan(List<Point> points) {
		RoutedPath path = routing.route(points);
		List<Double> fractions = routes.lineFractions(path.geometry(), points);
		List<Integer> legDurations = path.source() == Source.OSRM
				? path.legs().stream().map(Leg::durationS).toList() : List.of();
		List<Offset> offsets = RouteOffsets.compute(fractions, path.distanceM(), path.durationS(), legDurations);
		return new Plan(path, offsets);
	}

	record Plan(RoutedPath path, List<Offset> offsets) {
	}

}
