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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Peak hours of a route: the usual ones until it gets its own (API specification §2.9.9). */
@IntegrationTest
class PeakHoursTests {

	private static final String LIST = "/admin/v1/routes/peak-hours";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private GeoApi api;

	private UUID route;

	private String path;

	@BeforeEach
	void setUp() throws Exception {
		api = new GeoApi(mvc, db, tokens);
		route = api.route(api.community("PILOT"), "OUTBOUND");
		path = "/admin/v1/routes/" + route + "/peak-hours";
	}

	@Test
	void aRouteHasTheUsualHoursUntilItGetsItsOwn() throws Exception {
		assertThat(listed("own")).containsExactly(false);
		assertThat(listed("windows.length()")).containsExactly(10);

		api.putJson(path, """
				{"windows":[{"weekday":6,"start":"08:00","end":"10:00"},{"weekday":1,"start":"16:00","end":"18:30"},
				 {"weekday":1,"start":"06:00","end":"08:00"}]}""")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.own").value(true))
			.andExpect(jsonPath("$.windows.length()").value(3))
			.andExpect(jsonPath("$.windows[0].weekday").value(1))
			.andExpect(jsonPath("$.windows[0].start").value("06:00"))
			.andExpect(jsonPath("$.windows[2].weekday").value(6));
		assertThat(listed("own")).containsExactly(true);
		assertThat(db.fetchValue("SELECT count(*) FROM admin.audit_logs WHERE action = 'GEO_ROUTE_PEAK_HOURS_REPLACED' "
				+ "AND target_id = ?::text", route)).isEqualTo(1L);

		api.putJson(path, "{\"windows\":[]}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.own").value(true))
			.andExpect(jsonPath("$.windows").isEmpty());
		api.putJson(path, "{\"windows\":null}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.own").value(false))
			.andExpect(jsonPath("$.windows.length()").value(10))
			.andExpect(jsonPath("$.windows[0].start").value("06:30"));
	}

	@Test
	void hoursThatMakeNoSenseChangeNothing() throws Exception {
		for (String windows : List.of("[{\"weekday\":8,\"start\":\"06:00\",\"end\":\"07:00\"}]",
				"[{\"weekday\":1,\"start\":\"09:00\",\"end\":\"07:00\"}]",
				"[{\"weekday\":1,\"start\":\"06:00\",\"end\":\"08:00\"},{\"weekday\":1,\"start\":\"07:00\",\"end\":\"09:00\"}]",
				"[null]")) {
			api.putJson(path, "{\"windows\":" + windows + "}").andExpect(status().isBadRequest());
		}
		api.putJson(path, "{\"windows\":[{\"weekday\":1,\"start\":\"09:00\",\"end\":\"07:00\"}]}")
			.andExpect(jsonPath("$.errors[0].field").value("windows[0].end"));
		assertThat(listed("own")).containsExactly(false);
		api.putJson("/admin/v1/routes/" + UUID.randomUUID() + "/peak-hours", "{\"windows\":[]}")
			.andExpect(status().isNotFound());
	}

	@Test
	void analystsReadAndOnlyOperationsChange() throws Exception {
		read("ANALYST", 200);
		change("ANALYST", 403);
		read("OPERATIONS_MANAGER", 200);
		change("OPERATIONS_MANAGER", 200);
		change("PLATFORM_ADMIN", 200);
		read("FINANCE_OFFICER", 403);
		change("FINANCE_OFFICER", 403);
		api.rider(get(LIST)).andExpect(status().isUnauthorized());
	}

	private void read(String role, int status) throws Exception {
		mvc.perform(get(LIST).header(HttpHeaders.AUTHORIZATION, new StaffTokens(db, tokens).staffToken(role)))
			.andExpect(status().is(status));
	}

	private void change(String role, int status) throws Exception {
		mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, new StaffTokens(db, tokens).staffToken(role))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"windows\":[]}")).andExpect(status().is(status));
	}

	private <T> List<T> listed(String member) throws Exception {
		return JsonPath.read(api.body(api.admin(get(LIST)).andExpect(status().isOk())),
				"$[?(@.id == '" + route + "')]." + member);
	}

}
