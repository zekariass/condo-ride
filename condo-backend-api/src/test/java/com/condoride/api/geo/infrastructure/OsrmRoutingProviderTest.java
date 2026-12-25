package com.condoride.api.geo.infrastructure;

import java.net.SocketTimeoutException;
import java.util.List;

import com.condoride.api.geo.application.RoutingProvider.RoutedPath;
import com.condoride.api.geo.application.RoutingProvider.Source;
import com.condoride.api.geo.application.RoutingProvider.TravelMatrix;
import com.condoride.api.platform.persistence.Geo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.locationtech.jts.geom.Point;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** The OSRM adapter against canned OSRM answers, and the labelled straight-line fallback. */
class OsrmRoutingProviderTest {

	static final Point AYAT = Geo.point(9.0207, 38.8786);

	static final Point CMC = Geo.point(9.0219, 38.8412);

	static final Point MEGENAGNA = Geo.point(9.02, 38.802);

	MockRestServiceServer server;

	OsrmRoutingProvider osrm;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl("http://osrm.test");
		server = MockRestServiceServer.bindTo(builder).build();
		osrm = new OsrmRoutingProvider(builder.build(), "driving", new StraightLineRouting(1.3, 22));
	}

	@Test
	void parsesTheRouteGeometryDistanceDurationAndLegs() {
		server.expect(requestTo("http://osrm.test/route/v1/driving/38.878600,9.020700;38.841200,9.021900;"
				+ "38.802000,9.020000?overview=full&geometries=geojson&steps=false"))
			.andRespond(withSuccess("""
					{"code":"Ok","routes":[{"distance":8823.4,"duration":721.6,"weight":721.6,
					  "geometry":{"type":"LineString","coordinates":[[38.8786,9.0207],[38.86,9.022],[38.8412,9.0219],[38.802,9.02]]},
					  "legs":[{"distance":4310.2,"duration":350.1,"summary":"","steps":[]},
					          {"distance":4513.2,"duration":371.5,"summary":"","steps":[]}]}],
					 "waypoints":[]}""", MediaType.APPLICATION_JSON));

		RoutedPath path = osrm.route(List.of(AYAT, CMC, MEGENAGNA));

		assertThat(path.source()).isEqualTo(Source.OSRM);
		assertThat(path.distanceM()).isEqualTo(8823);
		assertThat(path.durationS()).isEqualTo(722);
		assertThat(path.legs()).extracting(leg -> leg.durationS()).containsExactly(350, 372);
		assertThat(path.geometry().getNumPoints()).isEqualTo(4);
		assertThat(path.geometry().getSRID()).isEqualTo(Geo.WGS84);
		assertThat(path.geometry().getCoordinateN(1).getX()).isEqualTo(38.86);
		server.verify();
	}

	@Test
	void parsesTheTable() {
		server.expect(requestTo("http://osrm.test/table/v1/driving/38.878600,9.020700;38.841200,9.021900;"
				+ "38.802000,9.020000?sources=0&destinations=1;2&annotations=duration,distance"))
			.andRespond(withSuccess("""
					{"code":"Ok","durations":[[350.1,721.6]],"distances":[[4310.2,null]]}""",
					MediaType.APPLICATION_JSON));

		TravelMatrix matrix = osrm.matrix(List.of(AYAT), List.of(CMC, MEGENAGNA));

		assertThat(matrix.source()).isEqualTo(Source.OSRM);
		assertThat(matrix.durationsS()).containsExactly(List.of(350, 722));
		assertThat(matrix.distancesM().getFirst()).containsExactly(4310, null);
	}

	@Test
	void fallsBackToStraightLinesWhenOsrmFails() {
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("http://osrm.test/route/")))
			.andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
		assertThat(osrm.route(List.of(AYAT, MEGENAGNA)).source()).isEqualTo(Source.STRAIGHT_LINE);
	}

	@Test
	void fallsBackOnATimeout() {
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("http://osrm.test/table/")))
			.andRespond(withException(new SocketTimeoutException("Read timed out")));
		TravelMatrix matrix = osrm.matrix(List.of(AYAT), List.of(MEGENAGNA));
		assertThat(matrix.source()).isEqualTo(Source.STRAIGHT_LINE);
		assertThat(matrix.durationsS().getFirst().getFirst()).isPositive();
	}

	@Test
	void fallsBackWhenOsrmFindsNoRoute() {
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("http://osrm.test/route/")))
			.andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
				.body("{\"code\":\"NoRoute\",\"message\":\"Impossible route\"}"));
		assertThat(osrm.route(List.of(AYAT, MEGENAGNA)).source()).isEqualTo(Source.STRAIGHT_LINE);

		server.reset();
		server.expect(requestTo(org.hamcrest.Matchers.startsWith("http://osrm.test/route/")))
			.andRespond(withSuccess("{\"code\":\"Ok\",\"routes\":[]}", MediaType.APPLICATION_JSON));
		assertThat(osrm.route(List.of(AYAT, MEGENAGNA)).source()).isEqualTo(Source.STRAIGHT_LINE);
	}

	@Test
	void theFallbackAppliesTheDetourFactorAndAverageSpeed() {
		RoutedPath path = new StraightLineRouting(1.3, 22).route(List.of(AYAT, CMC, MEGENAGNA));
		double ayatToCmc = StraightLineRouting.haversineMetres(AYAT, CMC);
		double cmcToMegenagna = StraightLineRouting.haversineMetres(CMC, MEGENAGNA);

		assertThat(path.source()).isEqualTo(Source.STRAIGHT_LINE);
		assertThat(ayatToCmc).isCloseTo(4110, within(60.0));
		assertThat(path.legs().getFirst().distanceM()).isEqualTo((int) Math.round(ayatToCmc * 1.3));
		assertThat(path.distanceM()).isCloseTo((int) Math.round((ayatToCmc + cmcToMegenagna) * 1.3), within(1));
		// 22 km/h = 6.11 m/s
		assertThat(path.legs().getFirst().durationS())
			.isEqualTo((int) Math.round(ayatToCmc * 1.3 / (22_000.0 / 3600)));
		assertThat(path.geometry().getNumPoints()).isEqualTo(3);
	}

}
