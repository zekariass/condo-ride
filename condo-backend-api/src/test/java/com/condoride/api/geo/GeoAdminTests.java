package com.condoride.api.geo;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Result;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin CRUD for communities, places and pickup zones: authorisation and one audit row per mutation. */
@IntegrationTest
class GeoAdminTests {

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
	void adminEndpointsNeedAStaffTokenWithAGeographyRole() throws Exception {
		mvc.perform(get("/admin/v1/routes"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		// A rider token has the wrong audience for /admin/v1.
		String rider = tokens.issueForUser(UUID.randomUUID(), List.of("PASSENGER")).value();
		mvc.perform(get("/admin/v1/communities").header(HttpHeaders.AUTHORIZATION, "Bearer " + rider))
			.andExpect(status().isUnauthorized());
		StaffTokens staffTokens = new StaffTokens(db, tokens);
		String support = staffTokens.staffToken("SUPPORT_AGENT");
		mvc.perform(get("/admin/v1/places").header(HttpHeaders.AUTHORIZATION, support))
			.andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		mvc.perform(post("/admin/v1/routes").header(HttpHeaders.AUTHORIZATION, support)
			.contentType("application/json")
			.content("{\"code\":\"X-1\",\"nameEn\":\"x\",\"nameAm\":\"x\",\"directionType\":\"OTHER\"}"))
			.andExpect(status().isForbidden());
		String admin = staffTokens.staffToken("PLATFORM_ADMIN");
		mvc.perform(get("/admin/v1/pickup-zones").header(HttpHeaders.AUTHORIZATION, admin))
			.andExpect(status().isOk());
	}

	@Test
	void communitiesAreCreatedAndPatchedWithAnAuditRowEach() throws Exception {
		String slug = "ayat-" + GeoApi.unique();
		String body = api.body(api.admin(post("/admin/v1/communities"), """
				{"slug":"%s","nameEn":"Ayat","nameAm":"አያት","subcity":"Yeka","centroid":{"lat":9.0205,"lng":38.879}}"""
			.formatted(slug))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("PLANNED"))
			.andExpect(jsonPath("$.membershipMode").value("OPEN"))
			.andExpect(jsonPath("$.centroid.lat").value(9.0205))
			.andExpect(jsonPath("$.woreda").doesNotExist()));
		UUID id = UUID.fromString(JsonPath.read(body, "$.id"));

		api.admin(patch("/admin/v1/communities/" + id), "{\"status\":\"PILOT\",\"woreda\":\"03\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PILOT"))
			.andExpect(jsonPath("$.woreda").value("03"))
			.andExpect(jsonPath("$.nameAm").value("አያት"));

		api.admin(post("/admin/v1/communities"), """
				{"slug":"%s","nameEn":"Other","nameAm":"ሌላ","centroid":{"lat":9,"lng":38.8}}""".formatted(slug))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.errors[0].field").value("slug"));

		Result<Record> audit = auditRows(id);
		assertThat(audit.map(row -> row.get("action", String.class)))
			.containsExactly("GEO_COMMUNITY_CREATED", "GEO_COMMUNITY_UPDATED");
		Record update = audit.get(1);
		assertThat(update.get("actor_type", String.class)).isEqualTo("STAFF");
		assertThat(update.get("actor_id", UUID.class)).isEqualTo(api.staffId);
		assertThat(update.get("actor_role", String.class)).isEqualTo("OPERATIONS_MANAGER");
		assertThat(update.get("before", String.class)).contains("\"status\": \"PLANNED\"");
		assertThat(update.get("after", String.class)).contains("\"status\": \"PILOT\"");
		assertThat(update.get("correlation_id", String.class)).isNotBlank();
	}

	@Test
	void pickupNeedsTheComplianceCheckFirst() throws Exception {
		UUID community = api.community("ACTIVE");
		api.admin(post("/admin/v1/places"), """
				{"type":"HUB","communityId":"%s","nameEn":"Gate","nameAm":"በር","location":{"lat":9.02,"lng":38.88},
				 "pickupAllowed":true}""".formatted(community))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("pickupAllowed"));

		UUID place = api.place(community, "HUB", "Gate " + GeoApi.unique(), "በር", 9.02, 38.88);
		api.admin(patch("/admin/v1/places/" + place), "{\"pickupAllowed\":true}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("pickupAllowed"));
		api.admin(post("/admin/v1/places/" + place + "/compliance-check"), "{\"note\":\"Signage and lay-by ok\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.complianceCheckedAt").exists())
			.andExpect(jsonPath("$.pickupAllowed").value(false));
		api.admin(patch("/admin/v1/places/" + place), "{\"pickupAllowed\":true,\"instructionsEn\":\"By the gate\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.pickupAllowed").value(true))
			.andExpect(jsonPath("$.dropoffAllowed").value(true))
			.andExpect(jsonPath("$.instructionsEn").value("By the gate"));
		api.admin(patch("/admin/v1/places/" + place), "{\"pickupAllowed\":false,\"dropoffAllowed\":false}")
			.andExpect(status().isBadRequest());

		assertThat(auditRows(place).map(row -> row.get("action", String.class))).containsExactly("GEO_PLACE_CREATED",
				"GEO_PLACE_COMPLIANCE_CHECKED", "GEO_PLACE_UPDATED");
		assertThat(auditRows(place).get(1).get("reason", String.class)).isEqualTo("Signage and lay-by ok");
	}

	@Test
	void aliasesAreReplacedAsASet() throws Exception {
		UUID place = api.place(null, "LANDMARK", "Piassa " + GeoApi.unique(), "ፒያሳ", 9.0352, 38.752);
		api.putJson("/admin/v1/places/" + place + "/aliases",
				"[{\"alias\":\"Piazza\",\"lang\":\"en\"},{\"alias\":\"Piyasa\",\"lang\":\"am-Latn\"}]")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.aliases.length()").value(2));
		api.putJson("/admin/v1/places/" + place + "/aliases", "[{\"alias\":\"Arada\",\"lang\":\"am-Latn\"}]")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.aliases.length()").value(1))
			.andExpect(jsonPath("$.aliases[0].alias").value("Arada"));
		api.putJson("/admin/v1/places/" + place + "/aliases", "[{\"alias\":\"Piazza\",\"lang\":\"fr\"}]")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		api.putJson("/admin/v1/places/" + place + "/aliases",
				"[{\"alias\":\"Piazza\",\"lang\":\"en\"},{\"alias\":\"Piazza\",\"lang\":\"am-Latn\"}]")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("aliases[1].alias"));
		assertThat(auditRows(place)).hasSize(3);
	}

	@Test
	void placesArePagedByNameWithACursor() throws Exception {
		UUID community = api.community("ACTIVE");
		for (String name : List.of("Alpha", "Bravo", "Charlie")) {
			api.place(community, "STOP", name, "ስም", 9.0, 38.8);
		}
		String first = api.body(api.admin(get("/admin/v1/places").param("communityId", community.toString())
			.param("limit", "2")).andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2)));
		assertThat(JsonPath.<List<String>>read(first, "$.items[*].nameEn")).containsExactly("Alpha", "Bravo");
		String cursor = JsonPath.read(first, "$.nextCursor");
		api.admin(get("/admin/v1/places").param("communityId", community.toString())
			.param("limit", "2")
			.param("cursor", cursor))
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].nameEn").value("Charlie"))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		api.admin(get("/admin/v1/places").param("communityId", community.toString()).param("query", "brav"))
			.andExpect(jsonPath("$.items.length()").value(1));
		api.admin(get("/admin/v1/places").param("cursor", "not-a-cursor")).andExpect(status().isBadRequest());
	}

	@Test
	void pickupZonesGroupPlaces() throws Exception {
		UUID community = api.community("ACTIVE");
		UUID gate = api.place(community, "STOP", "Gate A", "በር ሀ", 9.02, 38.88);
		UUID gateB = api.place(community, "STOP", "Gate B", "በር ለ", 9.021, 38.881);
		String body = api.body(api.admin(post("/admin/v1/pickup-zones"), """
				{"communityId":"%s","nameEn":"North gates","nameAm":"ሰሜን በሮች","centroid":{"lat":9.0205,"lng":38.8805}}"""
			.formatted(community)).andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("ACTIVE")));
		UUID zone = UUID.fromString(JsonPath.read(body, "$.id"));
		api.putJson("/admin/v1/pickup-zones/" + zone + "/places",
				"{\"placeIds\":[\"" + gate + "\",\"" + gateB + "\"]}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.placeIds.length()").value(2));
		api.putJson("/admin/v1/pickup-zones/" + zone + "/places", "{\"placeIds\":[\"" + UUID.randomUUID() + "\"]}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("placeIds[0]"));
		api.admin(patch("/admin/v1/pickup-zones/" + zone), "{\"nameEn\":\"North\"}")
			.andExpect(jsonPath("$.nameEn").value("North"))
			.andExpect(jsonPath("$.placeIds.length()").value(2));
		assertThat(auditRows(zone).map(row -> row.get("action", String.class))).containsExactly(
				"GEO_PICKUP_ZONE_CREATED", "GEO_PICKUP_ZONE_PLACES_REPLACED", "GEO_PICKUP_ZONE_UPDATED");
	}

	@Test
	void everyRouteMutationWritesOneAuditRow() throws Exception {
		UUID community = api.community("ACTIVE");
		UUID from = api.pickupPlace(community, "From " + GeoApi.unique(), "ከ", 9.02, 38.88);
		UUID to = api.place(community, "STOP", "To " + GeoApi.unique(), "ወደ", 9.01, 38.76);
		UUID route = api.route(community, "OUTBOUND");
		UUID back = api.route(community, "RETURN");
		api.version(route, stops(stop(from, true, false), stop(to, false, true))).andExpect(status().isCreated());
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"ACTIVE\"}").andExpect(status().isOk());
		api.putJson("/admin/v1/routes/" + route + "/reverse", "{\"reverseRouteId\":\"" + back + "\"}")
			.andExpect(status().isOk());
		api.putJson("/admin/v1/routes/" + route + "/service-windows",
				"[{\"weekday\":1,\"start\":\"06:00\",\"end\":\"09:00\"}]").andExpect(status().isOk());
		// Failed changes leave no audit row.
		api.admin(patch("/admin/v1/routes/" + route), "{\"status\":\"DRAFT\"}").andExpect(status().isConflict());

		assertThat(auditRows(route).map(row -> row.get("action", String.class))).containsExactly("GEO_ROUTE_CREATED",
				"GEO_ROUTE_VERSION_CREATED", "GEO_ROUTE_UPDATED", "GEO_ROUTE_REVERSE_LINKED",
				"GEO_ROUTE_SERVICE_WINDOWS_REPLACED");
	}

	private Result<Record> auditRows(UUID targetId) {
		return db.resultQuery("SELECT action, actor_type, actor_id, actor_role, before::text AS before, "
				+ "after::text AS after, reason, correlation_id FROM admin.audit_logs WHERE target_id = ? ORDER BY id",
				targetId.toString()).fetch();
	}

}
