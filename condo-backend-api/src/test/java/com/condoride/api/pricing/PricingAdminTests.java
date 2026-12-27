package com.condoride.api.pricing;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admin pricing API: life cycle, separation of duties, roles, validation, audit and preview. */
@IntegrationTest
class PricingAdminTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	CommunityService communities;

	@Autowired
	PlaceService places;

	@Autowired
	RouteService routes;

	PricingFixture fixture;

	Staff officer;

	Staff approver;

	RouteDetail route;

	String category;

	@BeforeEach
	void setUp() {
		fixture = new PricingFixture(communities, places, routes, db);
		officer = staff("FINANCE_OFFICER");
		approver = staff("FINANCE_APPROVER");
		route = fixture.route();
		category = fixture.category();
	}

	@AfterEach
	void hideCategories() {
		fixture.hideCategories();
	}

	@Test
	void aFareTableIsDraftedReturnedCorrectedAndApproved() throws Exception {
		String created = body(call(officer, "POST", "/fare-tables", table(entry(0, 3, 12_000)))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.status").value("DRAFT"))
			.andExpect(jsonPath("$.version").value(1))
			.andExpect(jsonPath("$.routeCode").value(route.code()))
			.andExpect(jsonPath("$.roundingStepMinor").value(100))
			.andExpect(jsonPath("$.createdById").value(officer.id().toString()))
			.andExpect(jsonPath("$.createdByName").value("Test Staff"))
			.andExpect(jsonPath("$.submittedById").doesNotExist())
			.andExpect(jsonPath("$.entries[0].fromNameEn").value(route.locations().getFirst().place().nameEn()))
			.andExpect(jsonPath("$.entries[0].farePerSeat.amountMinor").value(12_000)));
		String id = JsonPath.read(created, "$.id");
		String path = "/fare-tables/" + id;

		call(approver, "POST", path + "/approve", null).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		call(officer, "POST", path + "/submit", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
			.andExpect(jsonPath("$.submittedById").value(officer.id().toString()));
		call(officer, "PUT", path, table(entry(0, 3, 1000))).andExpect(status().isConflict());
		call(approver, "POST", path + "/return", "{\"reason\":\" \"}").andExpect(status().isBadRequest());
		call(approver, "POST", path + "/return", "{\"reason\":\"Too high\"}").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DRAFT"))
			.andExpect(jsonPath("$.returnReason").value("Too high"));
		call(officer, "PUT", path, table(entry(0, 3, 11_000), entry(1, 3, 8000))).andExpect(status().isOk())
			.andExpect(jsonPath("$.entries.length()").value(2));
		call(officer, "POST", path + "/submit", null).andExpect(jsonPath("$.returnReason").doesNotExist());
		Instant before = Instant.now().minusMillis(1);
		String approved = body(call(approver, "POST", path + "/approve", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("ACTIVE"))
			.andExpect(jsonPath("$.effectiveTo").doesNotExist())
			.andExpect(jsonPath("$.approvedByName").value("Test Staff")));
		// No start was asked for: from the moment of approval, not from the draft.
		assertThat(Instant.parse(JsonPath.read(approved, "$.effectiveFrom"))).isAfter(before);
		call(approver, "POST", path + "/approve", null).andExpect(status().isConflict());

		assertThat(audit(id)).containsExactly("PRICING_FARE_TABLE_CREATED:FINANCE_OFFICER",
				"PRICING_FARE_TABLE_SUBMITTED:FINANCE_OFFICER", "PRICING_FARE_TABLE_RETURNED:FINANCE_APPROVER",
				"PRICING_FARE_TABLE_UPDATED:FINANCE_OFFICER", "PRICING_FARE_TABLE_SUBMITTED:FINANCE_OFFICER",
				"PRICING_FARE_TABLE_APPROVED:FINANCE_APPROVER");
		assertThat(db.fetchValue("SELECT reason || ':' || (before->>'status') || ':' || (after->>'status') "
				+ "FROM admin.audit_logs WHERE target_id = ? AND action LIKE '%RETURNED'", id))
			.isEqualTo("Too high:PENDING_APPROVAL:DRAFT");
	}

	@Test
	void nobodyDecidesOnARuleTheyCreatedEditedOrSubmitted() throws Exception {
		Staff both = staff("FINANCE_OFFICER", "FINANCE_APPROVER");
		Staff editor = staff("FINANCE_OFFICER", "FINANCE_APPROVER");
		Staff submitter = staff("FINANCE_OFFICER", "FINANCE_APPROVER");
		for (String path : List.of("/fare-tables", "/distance-rules", "/commission-rules")) {
			String json = switch (path) {
				case "/fare-tables" -> table(entry(0, 3, 12_000));
				case "/distance-rules" -> distance(3000, 25_000);
				default -> commission("CATEGORY", category, 1000);
			};
			String rule = path + "/" + JsonPath.read(body(call(both, "POST", path, json).andExpect(status().isCreated())), "$.id");
			call(editor, "PUT", rule, json).andExpect(status().isOk());
			call(submitter, "POST", rule + "/submit", null).andExpect(status().isOk());
			for (Staff author : List.of(both, editor, submitter)) {
				call(author, "POST", rule + "/approve", null).andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("FORBIDDEN"))
					.andExpect(jsonPath("$.detail").value(containsString("Another approver")));
				call(author, "POST", rule + "/return", "{\"reason\":\"x\"}").andExpect(status().isForbidden());
			}
			// Having submitted it once still counts after it was returned and submitted by somebody else.
			call(approver, "POST", rule + "/return", "{\"reason\":\"again\"}").andExpect(status().isOk());
			call(officer, "POST", rule + "/submit", null).andExpect(status().isOk());
			call(submitter, "POST", rule + "/approve", null).andExpect(status().isForbidden());
			call(approver, "POST", rule + "/approve", null).andExpect(status().isOk());
		}
	}

	@Test
	void eachEndpointHasItsRoles() throws Exception {
		String id = UUID.randomUUID().toString();
		record Endpoint(String method, String path, String json, List<String> allowed) {
		}
		List<String> read = List.of("FINANCE_OFFICER", "FINANCE_APPROVER", "OPERATIONS_MANAGER");
		List<String> edit = List.of("FINANCE_OFFICER");
		List<String> decide = List.of("FINANCE_APPROVER");
		List<Endpoint> endpoints = new ArrayList<>(
				List.of(new Endpoint("GET", "/fare-tables/" + id, null, read), new Endpoint("POST", "/fares/preview",
						"{\"routeId\":\"%s\",\"categoryCode\":\"CAR\"}".formatted(id), read)));
		for (String path : List.of("/fare-tables", "/distance-rules", "/commission-rules")) {
			String json = switch (path) {
				case "/fare-tables" -> "{\"routeId\":\"%s\",\"categoryCode\":\"NONE\",\"entries\":[]}".formatted(id);
				case "/distance-rules" -> distance(3000, 25_000).replace(category, "NONE");
				default -> commission("CATEGORY", "NONE", 1000);
			};
			endpoints.addAll(List.of(new Endpoint("GET", path, null, read), new Endpoint("POST", path, json, edit),
					new Endpoint("PUT", path + "/" + id, json, edit),
					new Endpoint("POST", path + "/" + id + "/submit", null, edit),
					new Endpoint("POST", path + "/" + id + "/approve", null, decide),
					new Endpoint("POST", path + "/" + id + "/return", "{\"reason\":\"x\"}", decide)));
		}
		for (String role : List.of("PLATFORM_ADMIN", "OPERATIONS_MANAGER", "VERIFICATION_OFFICER", "FINANCE_OFFICER",
				"FINANCE_APPROVER", "SUPPORT_AGENT", "SAFETY_OFFICER", "ANALYST")) {
			Staff staff = staff(role);
			for (Endpoint endpoint : endpoints) {
				int status = call(staff, endpoint.method(), endpoint.path(), endpoint.json()).andReturn()
					.getResponse()
					.getStatus();
				String what = role + " " + endpoint.method() + " " + endpoint.path();
				if (endpoint.allowed().contains(role)) {
					assertThat(status).as(what).isIn(200, 400, 404);
				}
				else {
					assertThat(status).as(what).isEqualTo(403);
				}
			}
		}
		mvc.perform(request(HttpMethod.GET, "/admin/v1/fare-tables")).andExpect(status().isUnauthorized());
	}

	@Test
	void financeReadsRoutesButNeverChangesThem() throws Exception {
		for (Staff staff : List.of(officer, approver)) {
			String path = "/routes/" + route.id();
			call(staff, "GET", "/routes", null).andExpect(status().isOk())
				.andExpect(jsonPath("$[*].id", hasItem(route.id().toString())));
			call(staff, "GET", path, null).andExpect(status().isOk());
			call(staff, "GET", path + "/versions", null).andExpect(status().isOk());

			String stops = "{\"locations\":[]}";
			call(staff, "POST", "/routes", "{\"code\":\"X-1\",\"nameEn\":\"x\",\"nameAm\":\"x\",\"directionType\":\"OTHER\"}")
				.andExpect(status().isForbidden());
			call(staff, "PATCH", path, "{\"nameEn\":\"Changed\"}").andExpect(status().isForbidden());
			call(staff, "POST", path + "/versions", stops).andExpect(status().isForbidden());
			call(staff, "POST", "/routes/preview", stops).andExpect(status().isForbidden());
			call(staff, "PUT", path + "/reverse", "{}").andExpect(status().isForbidden());
			call(staff, "PUT", path + "/service-windows", "[]").andExpect(status().isForbidden());
			call(staff, "GET", "/places", null).andExpect(status().isForbidden());
		}
		call(staff("VERIFICATION_OFFICER"), "GET", "/routes", null).andExpect(status().isForbidden());
	}

	@Test
	void fareTableEntriesMustBeBookablePairsOfTheRoute() throws Exception {
		call(officer, "POST", "/fare-tables",
				table(entry(3, 0, 1000), entry(0, 0, 1000), entry(2, 3, 1000), entry(0, 1, 1000), entry(0, 1, 1200)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[*].field", hasItems("entries[0]", "entries[0].fromPlaceId",
					"entries[0].toPlaceId", "entries[1]", "entries[2].fromPlaceId", "entries[4]")));
		call(officer, "POST", "/fare-tables", table("{\"fromPlaceId\":\"%s\",\"toPlaceId\":\"%s\",\"farePerSeat\":%s}"
			.formatted(UUID.randomUUID(), route.locations().get(3).placeId(), money(1000))))
			.andExpect(jsonPath("$.errors[0].field").value("entries[0].fromPlaceId"));
		call(officer, "POST", "/fare-tables", table().replace(category, "BIKE"))
			.andExpect(jsonPath("$.errors[0].field").value("categoryCode"));
		call(officer, "POST", "/fare-tables", table().replace(route.id().toString(), UUID.randomUUID().toString()))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("routeId"));
		call(officer, "POST", "/fare-tables", table().replace("\"entries\"",
				"\"effectiveFrom\":\"+200000-01-01T00:00:00Z\",\"entries\""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("effectiveFrom"));
	}

	@Test
	void amountsAreWholeSantimInEtb() throws Exception {
		for (String amount : List.of("0", "-100", "10000100", "12050")) {
			call(officer, "POST", "/fare-tables", table(entry(0, 3, 777).replace(":777,", ":" + amount + ",")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("entries[0].farePerSeat"));
		}
		for (String amount : List.of("120.75", "1e30", "null", "99999999999999999999")) {
			call(officer, "POST", "/fare-tables", table(entry(0, 3, 777).replace(":777,", ":" + amount + ",")))
				.andExpect(status().isBadRequest());
		}
		call(officer, "POST", "/fare-tables", table(entry(0, 3, 1000).replace("ETB", "USD")))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].message").value("must be in ETB"));
		// An amount left out is an error, not zero.
		call(officer, "POST", "/distance-rules",
				distance(3000, 25_000).replace("\"perMinute\":" + money(50), "\"perMinute\":{\"currency\":\"ETB\"}"))
			.andExpect(status().isBadRequest());
		call(officer, "POST", "/distance-rules", distance(3000, 2900))
			.andExpect(jsonPath("$.errors[0].field").value("maxFare"));
		call(officer, "POST", "/distance-rules", distance(3050, 25_000))
			.andExpect(jsonPath("$.errors[0].field").value("minFare"));
	}

	@Test
	void theScopeOfADraftIsFixedAndVersionsCountPerScope() throws Exception {
		String first = JsonPath.read(body(call(officer, "POST", "/distance-rules", distance(3000, 25_000))), "$.id");
		call(officer, "POST", "/distance-rules", distance(3000, 25_000)).andExpect(jsonPath("$.version").value(2));
		String other = fixture.category();
		call(officer, "POST", "/distance-rules", distance(3000, 25_000).replace(category, other))
			.andExpect(jsonPath("$.version").value(1));
		call(officer, "PUT", "/distance-rules/" + first, distance(3000, 25_000).replace(category, other))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("categoryCode"));
		call(officer, "GET", "/distance-rules?categoryCode=" + category, null)
			.andExpect(jsonPath("$[*].version").value(contains(2, 1)));
	}

	@Test
	void submittingChecksTheEntriesAgainstTheRouteOfToday() throws Exception {
		String id = JsonPath.read(body(call(officer, "POST", "/fare-tables", table(entry(0, 1, 1000)))), "$.id");
		fixture.reorder(route, 0, 2, 3);
		call(officer, "POST", "/fare-tables/" + id + "/submit", null).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("entries[0].toPlaceId"));
		call(officer, "GET", "/fare-tables/" + id, null).andExpect(jsonPath("$.status").value("DRAFT"))
			.andExpect(jsonPath("$.entries[0].toNameEn").value(route.locations().get(1).place().nameEn()));
	}

	@Test
	void aScheduledVersionTakesOverLaterAndTheOldOneStaysActiveUntilThen() throws Exception {
		String first = approve("/fare-tables", table(entry(0, 3, 10_000)));
		Instant start = Instant.now().plus(Duration.ofDays(7));
		String second = approve("/fare-tables",
				table(entry(0, 3, 12_000)).replace("\"entries\"", "\"effectiveFrom\":\"" + start + "\",\"entries\""));

		String query = "/fare-tables?routeId=" + route.id() + "&categoryCode=" + category;
		String active = body(call(officer, "GET", query + "&status=ACTIVE", null).andExpect(status().isOk())
			.andExpect(jsonPath("$[*].id").value(contains(second, first))));
		assertThat(JsonPath.<String>read(active, "$[1].effectiveTo")).isEqualTo(JsonPath.read(active, "$[0].effectiveFrom"));

		// Between them: the correction runs until the scheduled version starts.
		String third = approve("/fare-tables", table(entry(0, 3, 9000)));
		call(officer, "GET", "/fare-tables/" + third, null)
			.andExpect(jsonPath("$.effectiveTo").value(JsonPath.<String>read(active, "$[0].effectiveFrom")));
		call(officer, "GET", query + "&status=RETIRED", null).andExpect(jsonPath("$[*].id").value(contains(first)));
		assertThat(audit(first)).last().isEqualTo("PRICING_FARE_TABLE_REPLACED:FINANCE_APPROVER");
	}

	@Test
	void commissionScopesAreChecked() throws Exception {
		call(officer, "POST", "/commission-rules", commission("ROUTE", route.id().toString().toUpperCase(), 1500))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.scopeRef").value(route.id().toString()))
			.andExpect(jsonPath("$.fixed").doesNotExist());
		for (String json : List.of(commission("GLOBAL", category, 1), commission("ROUTE", "nonsense", 1),
				commission("CATEGORY", "BIKE", 1), commission("CATEGORY", "", 1),
				commission("ROUTE", UUID.randomUUID().toString(), 1))) {
			call(officer, "POST", "/commission-rules", json).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("scopeRef"));
		}
		call(officer, "POST", "/commission-rules", commission("CATEGORY", category, 10_001))
			.andExpect(status().isBadRequest());
	}

	@Test
	void thePreviewPricesEveryBookableSectionAndAcceptsDrafts() throws Exception {
		String preview = "{\"routeId\":\"%s\",\"categoryCode\":\"%s\"%s}";
		String none = preview.formatted(route.id(), category, "");
		approve("/commission-rules", commission("ROUTE", route.id().toString(), 1000));
		call(officer, "POST", "/fares/preview", none).andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("FARE_NOT_AVAILABLE"));

		String rule = JsonPath.read(body(call(officer, "POST", "/distance-rules", distance(3000, 25_000))), "$.id");
		String table = JsonPath.read(body(call(officer, "POST", "/fare-tables", table(entry(0, 3, 12_000)))), "$.id");
		call(officer, "POST", "/fare-tables/" + table + "/submit", null).andExpect(status().isOk());
		String drafts = preview.formatted(route.id(), category,
				",\"draftFareTableId\":\"%s\",\"draftDistanceRuleId\":\"%s\"".formatted(table, rule));
		// Pairs: 0→1, 0→2, 0→3, 1→2, 1→3. Stops 2 and 3 do not allow pickup.
		String body = body(call(staff("OPERATIONS_MANAGER"), "POST", "/fares/preview", drafts).andExpect(status().isOk())
			.andExpect(jsonPath("$.routeVersionId").value(route.currentVersion().id().toString()))
			.andExpect(jsonPath("$.sections.length()").value(5))
			.andExpect(jsonPath("$.sections[0].source").value("DISTANCE_RULE"))
			.andExpect(jsonPath("$.sections[2].source").value("FARE_TABLE"))
			.andExpect(jsonPath("$.fullRoute.farePerSeat.amountMinor").value(12_000))
			.andExpect(jsonPath("$.fullRoute.commission.amountMinor").value(1200))
			.andExpect(jsonPath("$.fullRoute.driverNet.amountMinor").value(10_800))
			.andExpect(jsonPath("$.fullRoute.lines[0].code").value("FIXED_FARE")));
		for (int i = 0; i < 5; i++) {
			List<Integer> lines = JsonPath.read(body, "$.sections[" + i + "].price.lines[*].amount.amountMinor");
			assertThat(lines.stream().mapToInt(Integer::intValue).sum())
				.isEqualTo(JsonPath.<Integer>read(body, "$.sections[" + i + "].price.farePerSeat.amountMinor"));
		}

		call(approver, "POST", "/fare-tables/" + table + "/approve", null).andExpect(status().isOk());
		call(officer, "POST", "/fares/preview", drafts).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("draftFareTableId"));
		call(officer, "POST", "/fares/preview",
				preview.formatted(route.id(), "CAR", ",\"draftDistanceRuleId\":\"" + rule + "\""))
			.andExpect(jsonPath("$.errors[0].field").value("draftDistanceRuleId"));
	}

	private String approve(String path, String json) throws Exception {
		String id = JsonPath.read(body(call(officer, "POST", path, json).andExpect(status().isCreated())), "$.id");
		call(officer, "POST", path + "/" + id + "/submit", null).andExpect(status().isOk());
		call(approver, "POST", path + "/" + id + "/approve", null).andExpect(status().isOk());
		return id;
	}

	private List<String> audit(String id) {
		return db.fetch("SELECT action || ':' || actor_role FROM admin.audit_logs WHERE target_id = ? ORDER BY id", id)
			.getValues(0, String.class);
	}

	private String table(String... entries) {
		return "{\"routeId\":\"%s\",\"categoryCode\":\"%s\",\"entries\":[%s]}".formatted(route.id(), category,
				String.join(",", entries));
	}

	private String entry(int from, int to, long santim) {
		return "{\"fromPlaceId\":\"%s\",\"toPlaceId\":\"%s\",\"farePerSeat\":%s}".formatted(
				route.locations().get(from).placeId(), route.locations().get(to).placeId(), money(santim));
	}

	private String distance(long min, long max) {
		return "{\"categoryCode\":\"%s\",\"base\":%s,\"perKm\":%s,\"perMinute\":%s,\"minFare\":%s,\"maxFare\":%s}"
			.formatted(category, money(2000), money(500), money(50), money(min), money(max));
	}

	private static String commission(String type, String ref, int bps) {
		return "{\"scopeType\":\"%s\",\"scopeRef\":\"%s\",\"rateBps\":%s}".formatted(type, ref, bps);
	}

	private static String money(long santim) {
		return "{\"amountMinor\":" + santim + ",\"currency\":\"ETB\"}";
	}

	private Staff staff(String... roles) {
		return new StaffTokens(db, tokens).staff(roles);
	}

	private ResultActions call(Staff staff, String method, String path, String json) throws Exception {
		var request = request(HttpMethod.valueOf(method), "/admin/v1" + path)
			.header(HttpHeaders.AUTHORIZATION, staff.bearer());
		return mvc.perform(json == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

}
