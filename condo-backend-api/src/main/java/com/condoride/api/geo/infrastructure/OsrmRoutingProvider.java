package com.condoride.api.geo.infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import com.condoride.api.geo.application.RoutingProvider;
import com.condoride.api.platform.persistence.Geo;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.GeometryFactory;
import org.locationtech.jts.geom.LineString;
import org.locationtech.jts.geom.Point;
import org.locationtech.jts.geom.PrecisionModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * OSRM HTTP API adapter (route and table services). Any failure — connection refused, timeout, an error code or an
 * unusable answer — is logged and answered by the straight-line fallback, labelled {@link Source#STRAIGHT_LINE}.
 */
class OsrmRoutingProvider implements RoutingProvider {

	private static final Logger log = LoggerFactory.getLogger(OsrmRoutingProvider.class);

	private static final GeometryFactory FACTORY = new GeometryFactory(new PrecisionModel(), Geo.WGS84);

	private final RestClient client;

	private final String profile;

	private final RoutingProvider fallback;

	/** @param client with the OSRM base URL and timeouts already set */
	OsrmRoutingProvider(RestClient client, String profile, RoutingProvider fallback) {
		this.client = client;
		this.profile = profile;
		this.fallback = fallback;
	}

	@Override
	public RoutedPath route(List<Point> waypoints) {
		StraightLineRouting.requireAtLeastTwo(waypoints);
		try {
			RouteResponse response = client.get()
				// Coordinates are digits, '.', ',', ';' and '-' only: safe in the path without variable encoding.
				.uri("/route/v1/" + profile + "/" + coordinates(waypoints)
						+ "?overview=full&geometries=geojson&steps=false")
				.retrieve()
				.body(RouteResponse.class);
			return toPath(response, waypoints.size());
		}
		catch (RestClientException | IllegalStateException ex) {
			log.warn("OSRM route failed ({}); using the straight-line fallback", ex.getClass().getSimpleName());
			return fallback.route(waypoints);
		}
	}

	@Override
	public TravelMatrix matrix(List<Point> sources, List<Point> destinations) {
		if (sources.isEmpty() || destinations.isEmpty()) {
			return new TravelMatrix(List.of(), List.of(), Source.OSRM);
		}
		List<Point> all = new ArrayList<>(sources);
		all.addAll(destinations);
		String sourceIndexes = indexes(0, sources.size());
		String destinationIndexes = indexes(sources.size(), all.size());
		try {
			TableResponse response = client.get()
				.uri("/table/v1/" + profile + "/" + coordinates(all) + "?sources=" + sourceIndexes
						+ "&destinations=" + destinationIndexes + "&annotations=duration,distance")
				.retrieve()
				.body(TableResponse.class);
			return toMatrix(response, sources.size(), destinations.size());
		}
		catch (RestClientException | IllegalStateException ex) {
			log.warn("OSRM table failed ({}); using the straight-line fallback", ex.getClass().getSimpleName());
			return fallback.matrix(sources, destinations);
		}
	}

	private static RoutedPath toPath(RouteResponse response, int waypointCount) {
		if (response == null || !"Ok".equals(response.code()) || response.routes() == null
				|| response.routes().isEmpty()) {
			throw new IllegalStateException("OSRM returned no route");
		}
		OsrmRoute route = response.routes().getFirst();
		if (route.geometry() == null || route.geometry().coordinates() == null
				|| route.geometry().coordinates().size() < 2 || route.legs() == null
				|| route.legs().size() != waypointCount - 1) {
			throw new IllegalStateException("OSRM route is incomplete");
		}
		Coordinate[] coordinates = route.geometry()
			.coordinates()
			.stream()
			.map(pair -> new Coordinate(pair.get(0), pair.get(1)))
			.toArray(Coordinate[]::new);
		LineString line = FACTORY.createLineString(coordinates);
		List<Leg> legs = route.legs()
			.stream()
			.map(leg -> new Leg((int) Math.round(leg.distance()), (int) Math.round(leg.duration())))
			.toList();
		return new RoutedPath(line, (int) Math.round(route.distance()), (int) Math.round(route.duration()), legs,
				Source.OSRM);
	}

	private static TravelMatrix toMatrix(TableResponse response, int rows, int columns) {
		if (response == null || !"Ok".equals(response.code()) || response.durations() == null
				|| response.durations().size() != rows) {
			throw new IllegalStateException("OSRM returned no table");
		}
		return new TravelMatrix(rounded(response.durations(), rows, columns),
				response.distances() == null ? null : rounded(response.distances(), rows, columns), Source.OSRM);
	}

	private static List<List<Integer>> rounded(List<List<Double>> values, int rows, int columns) {
		if (values.size() != rows) {
			throw new IllegalStateException("OSRM table has the wrong shape");
		}
		return values.stream().map(row -> {
			if (row == null || row.size() != columns) {
				throw new IllegalStateException("OSRM table has the wrong shape");
			}
			List<Integer> out = new ArrayList<>(columns);
			row.forEach(value -> out.add(value == null ? null : (int) Math.round(value)));
			return java.util.Collections.unmodifiableList(out);
		}).toList();
	}

	/** {@code lng,lat;lng,lat} with 6 decimals (about 0.1 m). */
	static String coordinates(List<Point> points) {
		return points.stream()
			.map(point -> String.format(Locale.ROOT, "%.6f,%.6f", point.getX(), point.getY()))
			.collect(Collectors.joining(";"));
	}

	private static String indexes(int fromInclusive, int toExclusive) {
		return IntStream.range(fromInclusive, toExclusive).mapToObj(Integer::toString).collect(Collectors.joining(";"));
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record RouteResponse(String code, List<OsrmRoute> routes) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record OsrmRoute(double distance, double duration, OsrmGeometry geometry, List<OsrmLeg> legs) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record OsrmGeometry(String type, List<List<Double>> coordinates) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record OsrmLeg(double distance, double duration) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record TableResponse(String code, List<List<Double>> durations, List<List<Double>> distances) {
	}

}
