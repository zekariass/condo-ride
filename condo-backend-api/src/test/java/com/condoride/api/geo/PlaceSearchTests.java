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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code GET /v1/places}: trigram search over Amharic, English and transliterated names (M1 test list). */
@IntegrationTest
class PlaceSearchTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	GeoApi api;

	UUID community;

	UUID megenagna;

	@BeforeEach
	void setUp() throws Exception {
		api = new GeoApi(mvc, db, tokens);
		community = api.community("ACTIVE");
		// The English name deliberately differs from the transliteration, so "Megenagna" can only match the alias.
		megenagna = api.place(community, "LANDMARK", "Unity Junction", "መገናኛ", 9.0200, 38.8020);
		api.putJson("/admin/v1/places/" + megenagna + "/aliases", """
				[{"alias":"Megenagna Adebabay","lang":"am-Latn"},{"alias":"Megenagna Square","lang":"en"}]""")
			.andExpect(status().isOk());
		api.place(community, "LANDMARK", "Meskel Square", "መስቀል አደባባይ", 9.0108, 38.7613);
	}

	@Test
	void anAmharicQueryFindsThePlace() throws Exception {
		assertThat(search("መገናኛ")).first().isEqualTo(megenagna.toString());
		// A partial Amharic word still matches.
		assertThat(search("መገና")).contains(megenagna.toString());
	}

	@Test
	void aTransliteratedQueryFindsThePlaceThroughItsAlias() throws Exception {
		assertThat(search("Megenagna")).first().isEqualTo(megenagna.toString());
		assertThat(search("megenagna adebabay")).first().isEqualTo(megenagna.toString());
		// Misspelt transliterations are common; trigrams still match.
		assertThat(search("Megenana")).first().isEqualTo(megenagna.toString());
	}

	@Test
	void englishNamesMatchCaseInsensitivelyAndUnrelatedQueriesFindNothing() throws Exception {
		assertThat(search("meskel")).hasSize(1);
		assertThat(search("Piassa")).isEmpty();
	}

	@Test
	void resultsCarryBothNamesAliasesAndPoint() throws Exception {
		api.rider(get("/v1/places").param("query", "Megenagna").param("communityId", community.toString()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$[0].nameEn").value("Unity Junction"))
			.andExpect(jsonPath("$[0].nameAm").value("መገናኛ"))
			.andExpect(jsonPath("$[0].type").value("LANDMARK"))
			.andExpect(jsonPath("$[0].location.lat").value(9.02))
			.andExpect(jsonPath("$[0].location.lng").value(38.802))
			.andExpect(jsonPath("$[0].aliases.length()").value(2))
			.andExpect(jsonPath("$[0].distanceM").doesNotExist());
	}

	@Test
	void nearBiasesTowardsCloserPlacesAndReportsTheDistance() throws Exception {
		UUID far = api.place(community, "STOP", "Bole Stop", "ቦሌ", 8.9957, 38.7869);
		UUID close = api.place(community, "STOP", "Bole Stop", "ቦሌ", 9.0200, 38.8790);
		String body = api.body(api.rider(get("/v1/places").param("query", "Bole Stop")
			.param("near", "9.0205,38.8790")
			.param("communityId", community.toString())).andExpect(status().isOk()));
		List<String> ids = JsonPath.read(body, "$[*].id");
		assertThat(ids).containsExactly(close.toString(), far.toString());
		assertThat(JsonPath.<Integer>read(body, "$[0].distanceM")).isLessThan(100);
	}

	@Test
	void typeFilterAndInactivePlacesAreRespected() throws Exception {
		assertThat(ids(api.rider(get("/v1/places").param("communityId", community.toString())
			.param("type", "STOP")))).isEmpty();
		api.admin(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
			.patch("/admin/v1/places/" + megenagna), "{\"status\":\"SUSPENDED\"}").andExpect(status().isOk());
		assertThat(search("Megenagna")).isEmpty();
	}

	@Test
	void aMalformedNearIsAValidationError() throws Exception {
		api.rider(get("/v1/places").param("near", "north"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("near"));
	}

	private List<String> search(String query) throws Exception {
		return ids(api.rider(get("/v1/places").param("query", query).param("communityId", community.toString())));
	}

	private List<String> ids(org.springframework.test.web.servlet.ResultActions result) throws Exception {
		return JsonPath.read(api.body(result.andExpect(status().isOk())), "$[*].id");
	}

}
