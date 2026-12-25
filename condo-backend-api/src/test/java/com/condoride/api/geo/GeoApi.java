package com.condoride.api.geo;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import com.condoride.api.StaffTokens;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Calls the geo endpoints as a staff member or a rider, and creates fixtures through the admin API. */
final class GeoApi {

	private static final AtomicInteger SEQUENCE = new AtomicInteger();

	final MockMvc mvc;

	final UUID staffId;

	private final String staffBearer;

	private final String userToken;

	GeoApi(MockMvc mvc, DSLContext db, AccessTokens tokens) {
		this.mvc = mvc;
		StaffTokens.Staff staff = new StaffTokens(db, tokens).staff("OPERATIONS_MANAGER");
		this.staffId = staff.id();
		this.staffBearer = staff.bearer();
		this.userToken = tokens.issueForUser(UUID.randomUUID(), List.of("PASSENGER")).value();
	}

	/** A short unique suffix for codes, slugs and names. */
	static String unique() {
		return Long.toString(System.nanoTime() % 1_000_000_000L, 36) + SEQUENCE.incrementAndGet();
	}

	ResultActions admin(MockHttpServletRequestBuilder request) throws Exception {
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, staffBearer));
	}

	ResultActions admin(MockHttpServletRequestBuilder request, String json) throws Exception {
		return admin(request.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	ResultActions rider(MockHttpServletRequestBuilder request) throws Exception {
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken));
	}

	String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString();
	}

	UUID community(String status) throws Exception {
		String slug = "c-" + unique();
		String body = body(admin(post("/admin/v1/communities"), """
				{"slug":"%s","nameEn":"Community %s","nameAm":"ማህበረሰብ %s","centroid":{"lat":9.02,"lng":38.80},
				 "status":"%s"}""".formatted(slug, slug, slug, status)).andExpect(status().isCreated()));
		return UUID.fromString(JsonPath.read(body, "$.id"));
	}

	/** An ACTIVE place that allows pickup and drop-off (compliance-checked). */
	UUID pickupPlace(UUID communityId, String nameEn, String nameAm, double lat, double lng) throws Exception {
		UUID id = place(communityId, "STOP", nameEn, nameAm, lat, lng);
		admin(post("/admin/v1/places/" + id + "/compliance-check"), "{\"note\":\"checked on site\"}")
			.andExpect(status().isOk());
		admin(patch("/admin/v1/places/" + id), "{\"pickupAllowed\":true}").andExpect(status().isOk());
		return id;
	}

	/** An ACTIVE drop-off-only place. */
	UUID place(UUID communityId, String type, String nameEn, String nameAm, double lat, double lng) throws Exception {
		String community = communityId == null ? "null" : "\"" + communityId + "\"";
		String body = body(admin(post("/admin/v1/places"), """
				{"type":"%s","communityId":%s,"nameEn":"%s","nameAm":"%s","location":{"lat":%s,"lng":%s},
				 "pickupAllowed":false}""".formatted(type, community, nameEn, nameAm, lat, lng))
			.andExpect(status().isCreated()));
		return UUID.fromString(JsonPath.read(body, "$.id"));
	}

	UUID route(UUID communityId, String direction) throws Exception {
		String code = "T-" + unique().toUpperCase();
		String body = body(admin(post("/admin/v1/routes"), """
				{"code":"%s","nameEn":"Route %s","nameAm":"መስመር %s","originCommunityId":"%s","directionType":"%s"}"""
			.formatted(code, code, code, communityId, direction)).andExpect(status().isCreated()));
		return UUID.fromString(JsonPath.read(body, "$.id"));
	}

	ResultActions version(UUID routeId, String locationsJson) throws Exception {
		return admin(post("/admin/v1/routes/" + routeId + "/versions"), "{\"locations\":" + locationsJson + "}");
	}

	static String stop(UUID placeId, boolean pickup, boolean dropoff) {
		return "{\"placeId\":\"%s\",\"pickupAllowed\":%s,\"dropoffAllowed\":%s}".formatted(placeId, pickup, dropoff);
	}

	static String stops(String... stops) {
		return "[" + String.join(",", stops) + "]";
	}

	ResultActions getRoute(UUID routeId) throws Exception {
		return admin(get("/admin/v1/routes/" + routeId));
	}

	ResultActions putJson(String path, String json) throws Exception {
		return admin(put(path), json);
	}

}
