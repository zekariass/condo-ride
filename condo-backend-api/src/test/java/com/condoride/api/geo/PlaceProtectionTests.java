package com.condoride.api.geo;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import com.condoride.api.IntegrationTest;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.api.geo.GeoApi.stop;
import static com.condoride.api.geo.GeoApi.stops;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** A place cannot be taken away from under an ACTIVE route, also when both change at the same moment. */
@IntegrationTest
class PlaceProtectionTests {

	private static final String SUSPEND = "{\"status\":\"SUSPENDED\"}";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	GeoApi api;

	UUID community;

	UUID start;

	UUID middle;

	UUID end;

	@BeforeEach
	void setUp() throws Exception {
		api = new GeoApi(mvc, db, tokens);
		community = api.community("PILOT");
		start = api.pickupPlace(community, "Start " + GeoApi.unique(), "መነሻ", 9.0207, 38.8786);
		middle = api.pickupPlace(community, "Middle " + GeoApi.unique(), "መካከል", 9.0219, 38.8412);
		end = api.pickupPlace(community, "End " + GeoApi.unique(), "መድረሻ", 9.0108, 38.7613);
	}

	@Test
	void aPlaceOfAnActiveRouteStaysInService() throws Exception {
		UUID route = route(stops(stop(start, true, false), stop(middle, true, false), stop(end, false, true)));
		place(middle, SUSPEND).andExpect(status().isOk());
		place(middle, "{\"status\":\"ACTIVE\"}").andExpect(status().isOk());
		move(route, "ACTIVE").andExpect(status().isOk());
		String code = JsonPath.read(api.body(api.getRoute(route)), "$.code");

		for (String change : List.of(SUSPEND, "{\"status\":\"RETIRED\"}", "{\"status\":\"DRAFT\"}",
				"{\"pickupAllowed\":false}")) {
			place(middle, change).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("INVALID_STATE"))
				.andExpect(jsonPath("$.detail", containsString(code)));
		}
		// The route only picks up in the middle and only drops off at the end.
		place(middle, "{\"dropoffAllowed\":false,\"instructionsEn\":\"By the gate\"}").andExpect(status().isOk());
		place(end, "{\"dropoffAllowed\":false}").andExpect(status().isConflict());
		place(end, "{\"pickupAllowed\":false}").andExpect(status().isOk());

		move(route, "PAUSED").andExpect(status().isOk());
		place(middle, SUSPEND).andExpect(status().isOk());
	}

	@Test
	void onlyTheCurrentVersionCounts() throws Exception {
		UUID route = route(stops(stop(start, true, false), stop(middle, true, true), stop(end, false, true)));
		move(route, "ACTIVE").andExpect(status().isOk());
		api.version(route, stops(stop(start, true, false), stop(end, false, true))).andExpect(status().isCreated());
		place(middle, SUSPEND).andExpect(status().isOk());
	}

	@Test
	void aRouteCannotBeActivatedOverAPlaceOutOfService() throws Exception {
		UUID route = route(stops(stop(start, true, false), stop(middle, true, true), stop(end, false, true)));
		place(middle, "{\"pickupAllowed\":false}").andExpect(status().isOk());
		move(route, "ACTIVE").andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail", containsString("Middle")));
		place(middle, "{\"pickupAllowed\":true}").andExpect(status().isOk());
		move(route, "ACTIVE").andExpect(status().isOk());
	}

	@Test
	void activatingARouteAndSuspendingItsPlaceAtOnceCannotBothSucceed() throws Exception {
		for (int i = 0; i < 10; i++) {
			UUID route = route(stops(stop(start, true, false), stop(middle, true, true), stop(end, false, true)));
			exactlyOne(() -> code(move(route, "ACTIVE")), () -> code(place(middle, SUSPEND)));
			move(route, "RETIRED").andExpect(status().isOk());
			place(middle, "{\"status\":\"ACTIVE\"}").andExpect(status().isOk());
		}
	}

	@Test
	void addingAVersionAndSuspendingItsPlaceAtOnceCannotBothSucceed() throws Exception {
		for (int i = 0; i < 10; i++) {
			UUID route = route(stops(stop(start, true, false), stop(end, false, true)));
			move(route, "ACTIVE").andExpect(status().isOk());
			exactlyOne(() -> code(api.version(route,
					stops(stop(start, true, false), stop(middle, true, true), stop(end, false, true)))),
					() -> code(place(middle, SUSPEND)));
			move(route, "RETIRED").andExpect(status().isOk());
			place(middle, "{\"status\":\"ACTIVE\"}").andExpect(status().isOk());
		}
	}

	@Test
	void anEmptyCommunityIdClearsTheCommunity() throws Exception {
		place(middle, "{\"nameEn\":\"Renamed\"}").andExpect(jsonPath("$.communityId").value(community.toString()));
		place(middle, "{\"communityId\":\"\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.communityId").doesNotExist());
		place(middle, "{\"communityId\":\"" + community + "\"}")
			.andExpect(jsonPath("$.communityId").value(community.toString()));
		for (String wrong : List.of("nonsense", UUID.randomUUID().toString())) {
			place(middle, "{\"communityId\":\"" + wrong + "\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("communityId"));
		}
	}

	private UUID route(String locations) throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		api.version(route, locations).andExpect(status().isCreated());
		return route;
	}

	private ResultActions move(UUID route, String status) throws Exception {
		return api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"" + status + "\"}");
	}

	private ResultActions place(UUID place, String json) throws Exception {
		return api.admin(patch("/admin/v1/places/" + place), json);
	}

	private static int code(ResultActions result) {
		return result.andReturn().getResponse().getStatus();
	}

	private static void exactlyOne(Callable<Integer> first, Callable<Integer> second) throws Exception {
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Integer> codes = pool.invokeAll(List.of(first, second)).stream().map(f -> f.resultNow()).toList();
			assertThat(codes).filteredOn(code -> code < 300).hasSize(1);
			assertThat(codes).filteredOn(code -> code >= 400 && code < 500).hasSize(1);
		}
	}

}
