package com.condoride.api.geo;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;

import static com.condoride.api.geo.GeoApi.stop;
import static com.condoride.api.geo.GeoApi.stops;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rider/driver reference reads (API specification §2.2). */
@IntegrationTest
class ReferenceDataTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	GeoApi api;

	@BeforeEach
	void setUp() {
		api = new GeoApi(mvc, db, tokens);
	}

	@Test
	void referenceReadsNeedAUserToken() throws Exception {
		for (String path : List.of("/v1/communities", "/v1/places", "/v1/pickup-zones", "/v1/routes",
				"/v1/vehicle-categories")) {
			mvc.perform(get(path)).andExpect(status().isUnauthorized());
		}
		String staff = new StaffTokens(db, tokens).staffToken("PLATFORM_ADMIN");
		mvc.perform(get("/v1/communities").header(HttpHeaders.AUTHORIZATION, staff))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void communitiesListOnlyPilotAndActiveWithAnETag() throws Exception {
		UUID pilot = api.community("PILOT");
		UUID planned = api.community("PLANNED");
		String body = api.body(api.rider(get("/v1/communities"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=300, private")));
		List<String> ids = JsonPath.read(body, "$[*].id");
		assertThat(ids).contains(pilot.toString()).doesNotContain(planned.toString());

		String etag = api.rider(get("/v1/communities")).andReturn().getResponse().getHeader(HttpHeaders.ETAG);
		assertThat(etag).startsWith("\"");
		api.rider(get("/v1/communities").header(HttpHeaders.IF_NONE_MATCH, etag))
			.andExpect(status().isNotModified())
			.andExpect(header().string(HttpHeaders.ETAG, etag));
		api.admin(patch("/admin/v1/communities/" + planned), "{\"status\":\"ACTIVE\"}").andExpect(status().isOk());
		api.rider(get("/v1/communities").header(HttpHeaders.IF_NONE_MATCH, etag)).andExpect(status().isOk());
	}

	@Test
	void onlyActiveRoutesWithAVersionAreListed() throws Exception {
		UUID community = api.community("ACTIVE");
		UUID from = api.pickupPlace(community, "Hub " + GeoApi.unique(), "መናኸሪያ", 9.0207, 38.8786);
		UUID to = api.place(null, "LANDMARK", "Square " + GeoApi.unique(), "አደባባይ", 9.0108, 38.7613);
		UUID active = api.route(community, "OUTBOUND");
		UUID draft = api.route(community, "RETURN");
		api.version(active, stops(stop(from, true, false), stop(to, false, true))).andExpect(status().isCreated());
		api.version(draft, stops(stop(from, true, false), stop(to, false, true))).andExpect(status().isCreated());
		api.admin(patch("/admin/v1/routes/" + active), "{\"status\":\"ACTIVE\"}").andExpect(status().isOk());
		api.putJson("/admin/v1/routes/" + active + "/service-windows",
				"[{\"weekday\":1,\"start\":\"06:00\",\"end\":\"10:00\"}]").andExpect(status().isOk());

		api.rider(get("/v1/routes").param("communityId", community.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].id").value(active.toString()))
			.andExpect(jsonPath("$[0].nameAm").exists())
			.andExpect(jsonPath("$[0].directionType").value("OUTBOUND"))
			.andExpect(jsonPath("$[0].currentVersion.routingSource").value("STRAIGHT_LINE"))
			.andExpect(jsonPath("$[0].geometry.type").value("LineString"))
			.andExpect(jsonPath("$[0].locations.length()").value(2))
			.andExpect(jsonPath("$[0].serviceWindows[0].start").value("06:00"));

		api.rider(get("/v1/routes/" + active + "/locations"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].seq").value(0))
			.andExpect(jsonPath("$[0].offsetM").value(0))
			.andExpect(jsonPath("$[0].pickupAllowed").value(true))
			.andExpect(jsonPath("$[1].dropoffAllowed").value(true))
			.andExpect(jsonPath("$[1].place.nameAm").value("አደባባይ"));
		api.rider(get("/v1/routes/" + draft + "/locations"))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void pickupZonesListActiveZonesWithTheirPlaces() throws Exception {
		UUID community = api.community("ACTIVE");
		UUID gate = api.place(community, "STOP", "Gate", "በር", 9.02, 38.88);
		String body = api.body(api.admin(post("/admin/v1/pickup-zones"), """
				{"communityId":"%s","nameEn":"Gates","nameAm":"በሮች","centroid":{"lat":9.02,"lng":38.88}}"""
			.formatted(community)));
		UUID zone = UUID.fromString(JsonPath.read(body, "$.id"));
		api.putJson("/admin/v1/pickup-zones/" + zone + "/places", "{\"placeIds\":[\"" + gate + "\"]}")
			.andExpect(status().isOk());
		api.admin(post("/admin/v1/pickup-zones"), """
				{"communityId":"%s","nameEn":"Old","nameAm":"አሮጌ","centroid":{"lat":9.02,"lng":38.88},"status":"RETIRED"}"""
			.formatted(community)).andExpect(status().isCreated());

		api.rider(get("/v1/pickup-zones").param("communityId", community.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.length()").value(1))
			.andExpect(jsonPath("$[0].nameAm").value("በሮች"))
			.andExpect(jsonPath("$[0].placeIds[0]").value(gate.toString()));
	}

	@Test
	void vehicleCategoriesAreSeededReferenceData() throws Exception {
		api.rider(get("/v1/vehicle-categories"))
			.andExpect(status().isOk())
			.andExpect(header().exists(HttpHeaders.ETAG))
			.andExpect(jsonPath("$[0].code").value("CAR"))
			.andExpect(jsonPath("$[0].nameAm").value("መኪና"))
			.andExpect(jsonPath("$[0].defaultMaxSeats").value(4))
			.andExpect(jsonPath("$[1].code").value("MINIVAN"))
			.andExpect(jsonPath("$[2].code").value("MINIBUS"));
	}

}
