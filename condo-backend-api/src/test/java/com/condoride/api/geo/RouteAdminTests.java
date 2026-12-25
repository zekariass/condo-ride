package com.condoride.api.geo;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.geo.GeoApi.stop;
import static com.condoride.api.geo.GeoApi.stops;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Routes → versions → ordered locations, offsets, validation, status, reverse links and service windows. */
@IntegrationTest
class RouteAdminTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	GeoApi api;

	UUID community;

	UUID ayat;

	UUID cmc;

	UUID megenagna;

	UUID meskel;

	@BeforeEach
	void setUp() throws Exception {
		api = new GeoApi(mvc, db, tokens);
		community = api.community("PILOT");
		ayat = api.pickupPlace(community, "Ayat " + GeoApi.unique(), "አያት", 9.0207, 38.8786);
		cmc = api.pickupPlace(community, "CMC " + GeoApi.unique(), "ሲኤምሲ", 9.0219, 38.8412);
		megenagna = api.pickupPlace(null, "Megenagna " + GeoApi.unique(), "መገናኛ", 9.0200, 38.8020);
		meskel = api.place(null, "LANDMARK", "Meskel " + GeoApi.unique(), "መስቀል አደባባይ", 9.0108, 38.7613);
	}

	@Test
	void aVersionStoresOrderedLocationsWithOffsetsThatIncreaseAlongTheRoute() throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		String body = api.body(api.version(route, stops(stop(ayat, true, false), stop(cmc, true, true),
				stop(megenagna, true, true), stop(meskel, false, true)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.currentVersion.version").value(1))
			// Tests run without OSRM: the labelled fallback answers.
			.andExpect(jsonPath("$.currentVersion.routingSource").value("STRAIGHT_LINE"))
			.andExpect(jsonPath("$.stopCount").value(4))
			.andExpect(jsonPath("$.geometry.type").value("LineString"))
			.andExpect(jsonPath("$.locations[0].placeId").value(ayat.toString()))
			.andExpect(jsonPath("$.locations[3].place.nameAm").value("መስቀል አደባባይ"))
			.andExpect(jsonPath("$.locations[3].pickupAllowed").value(false)));

		List<Integer> metres = JsonPath.read(body, "$.locations[*].offsetM");
		List<Integer> seconds = JsonPath.read(body, "$.locations[*].typicalOffsetS");
		int distance = JsonPath.read(body, "$.currentVersion.distanceM");
		int duration = JsonPath.read(body, "$.currentVersion.typicalDurationS");
		assertThat(metres.getFirst()).isZero();
		assertThat(metres).isSortedAccordingTo(Integer::compare).doesNotHaveDuplicates();
		assertThat(seconds).isSortedAccordingTo(Integer::compare).doesNotHaveDuplicates();
		assertThat(metres.getLast()).isEqualTo(distance);
		assertThat(seconds.getLast()).isEqualTo(duration);
		// Straight line × 1.3 detour at 22 km/h: Ayat → Meskel Square is about 13 km × 1.3.
		assertThat(distance).isBetween(15_000, 19_000);
		assertThat(duration).isEqualTo((int) Math.round(distance / (22_000.0 / 3600)));
	}

	@Test
	void offsetsStillIncreaseWhenTheRouteDoublesBackPastAnEarlierPoint() throws Exception {
		// Out to Meskel Square and back: the last stop lies next to the line's first segment.
		UUID nearStart = api.place(community, "STOP", "Near start " + GeoApi.unique(), "ቅርብ", 9.0204, 38.8700);
		UUID route = api.route(community, "OTHER");
		String body = api.body(api.version(route, stops(stop(ayat, true, false), stop(meskel, false, true),
				stop(nearStart, false, true))).andExpect(status().isCreated()));
		List<Integer> metres = JsonPath.read(body, "$.locations[*].offsetM");
		assertThat(metres).isSortedAccordingTo(Integer::compare).doesNotHaveDuplicates();
		assertThat(metres.get(2)).isGreaterThan(metres.get(1));
	}

	@Test
	void versionsAreImmutableAndNumbered() throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		api.version(route, stops(stop(ayat, true, false), stop(meskel, false, true))).andExpect(status().isCreated());
		api.version(route, stops(stop(ayat, true, false), stop(cmc, true, true), stop(meskel, false, true)))
			.andExpect(jsonPath("$.currentVersion.version").value(2))
			.andExpect(jsonPath("$.stopCount").value(3));
		api.admin(get("/admin/v1/routes/" + route + "/versions"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(2))
			.andExpect(jsonPath("$[0].version").value(2))
			.andExpect(jsonPath("$[0].current").value(true))
			.andExpect(jsonPath("$[0].approvedBy").value(api.staffId.toString()))
			.andExpect(jsonPath("$[1].stopCount").value(2))
			.andExpect(jsonPath("$[1].current").value(false));
	}

	@Test
	void locationRulesAreValidationErrors() throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		api.version(route, stops(stop(ayat, true, true)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("locations"));

		api.version(route, stops(stop(ayat, true, false), stop(cmc, true, true), stop(ayat, false, true)))
			.andExpect(jsonPath("$.errors[*].field", hasItem("locations[2].placeId")))
			.andExpect(jsonPath("$.errors[*].message", hasItem("repeated place")));

		api.version(route, stops(stop(UUID.randomUUID(), true, false), stop(meskel, false, true)))
			.andExpect(jsonPath("$.errors[*].field", hasItem("locations[0].placeId")));

		// First must allow pickup, last must allow drop-off.
		api.version(route, stops(stop(ayat, false, true), stop(cmc, true, false)))
			.andExpect(jsonPath("$.errors[*].field", hasItem("locations[0].pickupAllowed")))
			.andExpect(jsonPath("$.errors[*].field", hasItem("locations[1].dropoffAllowed")));

		// Meskel Square does not allow pickup: a route location may not widen the place's permissions.
		api.version(route, stops(stop(ayat, true, false), stop(meskel, true, true), stop(cmc, false, true)))
			.andExpect(jsonPath("$.errors[*].field", hasItem("locations[1].pickupAllowed")));

		api.version(route, stops(stop(ayat, true, false), stop(cmc, false, false), stop(meskel, false, true)))
			.andExpect(jsonPath("$.errors[*].field", hasItem("locations[1]")));

		api.admin(patch("/admin/v1/places/" + cmc), "{\"status\":\"SUSPENDED\"}").andExpect(status().isOk());
		api.version(route, stops(stop(ayat, true, false), stop(cmc, true, true), stop(meskel, false, true)))
			.andExpect(jsonPath("$.errors[*].message", hasItem("the place is not active")));

		api.admin(get("/admin/v1/routes/" + route + "/versions")).andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void statusFollowsTheLifecycle() throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"ACTIVE\"}")
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		api.version(route, stops(stop(ayat, true, false), stop(meskel, false, true))).andExpect(status().isCreated());
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"ACTIVE\",\"nameEn\":\"Ayat express\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.nameEn").value("Ayat express"));
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"DRAFT\"}").andExpect(status().isConflict());
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"PAUSED\"}").andExpect(status().isOk());
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"ACTIVE\"}").andExpect(status().isOk());
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"RETIRED\"}").andExpect(status().isOk());
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"ACTIVE\"}").andExpect(status().isConflict());
		api.version(route, stops(stop(ayat, true, false), stop(meskel, false, true)))
			.andExpect(status().isConflict());
	}

	@Test
	void aDuplicateCodeIsAConflict() throws Exception {
		String code = "D-" + GeoApi.unique().toUpperCase();
		String json = """
				{"code":"%s","nameEn":"One","nameAm":"አንድ","directionType":"OUTBOUND"}""".formatted(code);
		api.admin(post("/admin/v1/routes"), json)
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("DRAFT"))
			.andExpect(jsonPath("$.stopCount").value(0))
			.andExpect(jsonPath("$.currentVersion").doesNotExist());
		api.admin(post("/admin/v1/routes"), json)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"))
			.andExpect(jsonPath("$.errors[0].field").value("code"));
	}

	@Test
	void theReverseLinkIsSetOnBothRoutesAndMovesWhenRelinked() throws Exception {
		UUID outbound = api.route(community, "OUTBOUND");
		UUID back = api.route(community, "RETURN");
		UUID other = api.route(community, "RETURN");

		api.putJson("/admin/v1/routes/" + outbound + "/reverse", "{\"reverseRouteId\":\"" + back + "\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reverseRouteId").value(back.toString()));
		api.getRoute(back).andExpect(jsonPath("$.reverseRouteId").value(outbound.toString()));

		// Relinking to another route clears the old partner.
		api.putJson("/admin/v1/routes/" + other + "/reverse", "{\"reverseRouteId\":\"" + outbound + "\"}")
			.andExpect(status().isOk());
		api.getRoute(outbound).andExpect(jsonPath("$.reverseRouteId").value(other.toString()));
		api.getRoute(back).andExpect(jsonPath("$.reverseRouteId").doesNotExist());

		api.putJson("/admin/v1/routes/" + outbound + "/reverse", "{\"reverseRouteId\":\"" + outbound + "\"}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("reverseRouteId"));

		api.putJson("/admin/v1/routes/" + outbound + "/reverse", "{\"reverseRouteId\":null}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.reverseRouteId").doesNotExist());
		api.getRoute(other).andExpect(jsonPath("$.reverseRouteId").doesNotExist());
	}

	@Test
	void serviceWindowsAreReplacedAndValidated() throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		api.putJson("/admin/v1/routes/" + route + "/service-windows", """
				[{"weekday":2,"start":"16:00","end":"20:30"},{"weekday":1,"start":"06:00","end":"10:00"},
				 {"weekday":1,"start":"16:00","end":"20:00"}]""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(3))
			.andExpect(jsonPath("$[0].weekday").value(1))
			.andExpect(jsonPath("$[0].start").value("06:00"));
		api.getRoute(route)
			.andExpect(jsonPath("$.serviceWindows.length()").value(3))
			.andExpect(jsonPath("$.serviceWindows[2].end").value("20:30"));

		api.putJson("/admin/v1/routes/" + route + "/service-windows", """
				[{"weekday":1,"start":"06:00","end":"10:00"},{"weekday":1,"start":"09:00","end":"11:00"}]""")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		api.putJson("/admin/v1/routes/" + route + "/service-windows", "[{\"weekday\":8,\"start\":\"06:00\",\"end\":\"05:00\"}]")
			.andExpect(status().isBadRequest());
		api.putJson("/admin/v1/routes/" + route + "/service-windows", "[{\"weekday\":3,\"start\":\"10:00\",\"end\":\"09:00\"}]")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("[0].end"));

		api.putJson("/admin/v1/routes/" + route + "/service-windows", "[]").andExpect(status().isOk());
		api.getRoute(route).andExpect(jsonPath("$.serviceWindows.length()").value(0));
	}

	@Test
	void previewRoutesTheLineWithoutSavingAnything() throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		api.admin(post("/admin/v1/routes/preview"), "{\"locations\":" + stops(stop(ayat, true, false),
				stop(megenagna, false, true), stop(meskel, false, true)) + "}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.geometry.type").value("LineString"))
			.andExpect(jsonPath("$.geometry.coordinates[0][0]").value(38.8786))
			.andExpect(jsonPath("$.geometry.coordinates[0][1]").value(9.0207))
			.andExpect(jsonPath("$.routingSource").value("STRAIGHT_LINE"))
			.andExpect(jsonPath("$.locations.length()").value(3))
			.andExpect(jsonPath("$.locations[2].seq").value(2));
		api.admin(get("/admin/v1/routes/" + route + "/versions")).andExpect(jsonPath("$.length()").value(0));
	}

	@Test
	void listsFilterByCommunityAndStatus() throws Exception {
		UUID route = api.route(community, "OUTBOUND");
		api.admin(get("/admin/v1/routes").param("communityId", community.toString()).param("status", "DRAFT"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].id").value(route.toString()))
			.andExpect(jsonPath("$[0].originCommunityId").value(community.toString()));
		api.admin(get("/admin/v1/routes").param("communityId", community.toString()).param("status", "ACTIVE"))
			.andExpect(jsonPath("$.length()").value(0));
	}

}
