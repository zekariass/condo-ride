package com.condoride.api.admin;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.condoride.api.IntegrationTest;
import com.condoride.api.RuleChanges;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import org.hamcrest.Matchers;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Rules in the console (API specification §2.9.14). What they do is tested where they count. */
@IntegrationTest
class RuleTests {

	private static final String PATH = "/admin/v1/rules";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private StaffTokens staff;

	private Staff admin;

	@BeforeEach
	void setUp() {
		staff = new StaffTokens(db, tokens);
		admin = staff.staff("PLATFORM_ADMIN");
	}

	@AfterEach
	void forget() {
		RuleChanges.forget(db);
	}

	private ResultActions read(String bearer, String path) throws Exception {
		return mvc.perform(get(PATH + path).header(HttpHeaders.AUTHORIZATION, bearer));
	}

	private ResultActions change(String bearer, String key, int version, String values, String reason) throws Exception {
		return mvc.perform(put(PATH + "/" + key).header(HttpHeaders.AUTHORIZATION, bearer)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"version\":%d,\"values\":%s,\"reason\":\"%s\"}".formatted(version, values, reason)));
	}

	private ResultActions cancellation(int version, int minutes, int percent) throws Exception {
		return change(admin.bearer(), "cancellation", version,
				"{\"freeUntilMinutes\":%d,\"feePercent\":%d}".formatted(minutes, percent), " Holidays ");
	}

	@Test
	void theUsualValuesCountUntilSomebodyChangesThem() throws Exception {
		read(admin.bearer(), "").andExpect(status().isOk())
			.andExpect(jsonPath("$[*].key",
					Matchers.contains("block_pickup", "booking_times", "cancellation", "cash", "joining", "ranking",
							"waiting")))
			.andExpect(jsonPath("$[2].version").value(1))
			.andExpect(jsonPath("$[2].values[0].name").value("freeUntilMinutes"))
			.andExpect(jsonPath("$[2].values[0].unit").value("MINUTES"))
			.andExpect(jsonPath("$[2].values[0].value").value(60))
			.andExpect(jsonPath("$[2].values[0].usual").value(60))
			.andExpect(jsonPath("$[2].values[0].max").value(60))
			.andExpect(jsonPath("$[2].changedBy").doesNotExist())
			.andExpect(jsonPath("$[4].values[0].unit").value("SWITCH"))
			.andExpect(jsonPath("$[5].version").value(3))
			.andExpect(jsonPath("$[6].values[*].name", Matchers.contains("CAR", "MINIBUS", "MINIVAN")));
		read(admin.bearer(), "/cancellation/versions").andExpect(status().isOk()).andExpect(jsonPath("$").isEmpty());
	}

	@Test
	void aChangeCountsAtOnceAndIsKept() throws Exception {
		cancellation(1, 30, 20).andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(2))
			.andExpect(jsonPath("$.values[0].value").value(30))
			.andExpect(jsonPath("$.values[0].usual").value(60))
			.andExpect(jsonPath("$.reason").value("Holidays"))
			.andExpect(jsonPath("$.changedBy.id").value(admin.id().toString()))
			.andExpect(jsonPath("$.changedBy.name").value("Test Staff"));
		cancellation(2, 60, 50).andExpect(status().isOk()).andExpect(jsonPath("$.version").value(3));
		read(admin.bearer(), "").andExpect(jsonPath("$[2].version").value(3))
			.andExpect(jsonPath("$[2].changedAt").isNotEmpty());
		read(admin.bearer(), "/cancellation/versions").andExpect(jsonPath("$[*].version", Matchers.contains(3, 2)))
			.andExpect(jsonPath("$[1].values.feePercent").value(20));
		assertThat(db.fetch("SELECT before::text, after::text, reason FROM admin.audit_logs "
				+ "WHERE action = 'RULES_CHANGED' AND target_id = 'cancellation' AND actor_id = ? ORDER BY id", admin.id())
			.getFirst()
			.intoArray()).containsExactly("{\"feePercent\": 50, \"freeUntilMinutes\": 60}",
					"{\"feePercent\": 20, \"freeUntilMinutes\": 30}", "Holidays");
		assertThatThrownBy(() -> db.execute("UPDATE admin.policy_settings SET version = 9")).hasMessageContaining("append-only");
	}

	/** Stricter than the terms of use, or senseless. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			cancellation  | 1 | {"freeUntilMinutes":61,"feePercent":50}  | values.freeUntilMinutes
			cancellation  | 1 | {"freeUntilMinutes":60,"feePercent":51}  | values.feePercent
			cancellation  | 1 | {"freeUntilMinutes":60}                  | values.feePercent
			cancellation  | 1 | {"freeUntilMinutes":30,"feePercent":50,"x":1} | values
			cancellation  | 1 | {"freeUntilMinutes":60,"feePercent":50}  | values
			waiting       | 1 | {"CAR":2,"MINIVAN":3,"MINIBUS":5}        | values.CAR
			booking_times | 1 | {"cutoffMinutes":721}                    | values.cutoffMinutes
			block_pickup  | 1 | {"allowed":1,"surchargeBirr":0,"maxDistanceMetres":500,"maxPerRide":2,"detourMinutes":4}  | values.surchargeBirr
			joining       | 1 | {"allowed":2,"driverResponseSeconds":120,"minPickupLeadSeconds":180}  | values.allowed
			joining       | 1 | {"allowed":1,"driverResponseSeconds":120,"minPickupLeadSeconds":119}  | values.minPickupLeadSeconds
			ranking       | 3 | {"time":0,"originWalk":0,"destinationWalk":0,"fare":0,"reliability":0,"fill":0} | values.time
			""")
	void limitsHold(String key, int version, String values, String field) throws Exception {
		change(admin.bearer(), key, version, values, "for a test").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[*].field", Matchers.hasItem(field)));
	}

	@Test
	void anotherPersonsChangeIsNotOverwritten() throws Exception {
		cancellation(1, 30, 50).andExpect(status().isOk());
		cancellation(1, 45, 50).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
		List<Callable<Integer>> both = List.of(20, 10)
			.stream()
			.map(minutes -> (Callable<Integer>) () -> cancellation(2, minutes, 50).andReturn().getResponse().getStatus())
			.toList();
		try (var pool = Executors.newFixedThreadPool(2)) {
			List<Integer> answers = pool.invokeAll(both).stream().map(Future::resultNow).toList();
			assertThat(answers).containsExactlyInAnyOrder(200, 409);
		}
	}

	@Test
	void onlyThePlatformAdministratorChangesRules() throws Exception {
		Staff operations = staff.staff("OPERATIONS_MANAGER");
		read(operations.bearer(), "").andExpect(status().isOk());
		change(operations.bearer(), "cancellation", 1, "{\"freeUntilMinutes\":30,\"feePercent\":50}", "for a test")
			.andExpect(status().isForbidden());
		change(admin.bearer(), "cancellation", 1, "{\"freeUntilMinutes\":30,\"feePercent\":50}", "  no  ")
			.andExpect(status().isBadRequest());
		change(admin.bearer(), "unknown", 1, "{\"x\":1}", "for a test").andExpect(status().isNotFound());
		read(admin.bearer(), "/unknown/versions").andExpect(status().isNotFound());
	}

	@ParameterizedTest
	@ValueSource(strings = { "SUPPORT_AGENT", "FINANCE_OFFICER", "FINANCE_APPROVER", "SAFETY_OFFICER", "ANALYST",
			"VERIFICATION_OFFICER" })
	void othersDoNotSeeThem(String role) throws Exception {
		read(staff.staffToken(role), "").andExpect(status().isForbidden());
	}

	/** After a release with a new field or narrower limits, old rows still work. */
	@Test
	void storedValuesOfAnOlderReleaseStayUsable() throws Exception {
		db.execute("INSERT INTO admin.policy_settings (id, key, version, value, reason, created_by, created_at) "
				+ "VALUES (?, 'cancellation', 7, '{\"freeUntilMinutes\": 90, \"gone\": 1}', 'old', ?, now())",
				UUID.randomUUID(), admin.id());
		read(admin.bearer(), "").andExpect(jsonPath("$[2].version").value(7))
			.andExpect(jsonPath("$[2].values[*].value", Matchers.contains(60, 50)));
	}

}
