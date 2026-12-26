package com.condoride.api.admin;

import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Reading the audit log (API specification §2.9.15). */
@IntegrationTest
class AuditLogTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private StaffTokens staff;

	private Staff admin;

	/** Did everything in these tests. */
	private Staff actor;

	@BeforeEach
	void setUp() {
		staff = new StaffTokens(db, tokens);
		admin = staff.staff("PLATFORM_ADMIN");
		actor = staff.staff("VERIFICATION_OFFICER");
	}

	private void entry(String action, String targetId, String at) {
		db.execute("INSERT INTO admin.audit_logs (actor_type, actor_id, action, target_type, target_id, before, after, "
				+ "reason, ip, correlation_id, at) VALUES ('STAFF', ?, ?, 'THING', ?, NULL, '{\"a\": {\"b\": 1}}', 'why', "
				+ "'10.1.2.3', 'c-1', ?::timestamptz)", actor.id(), action, targetId, at);
	}

	private ResultActions read(String filter) throws Exception {
		return mvc.perform(
				get("/admin/v1/audit-logs?" + filter).header(HttpHeaders.AUTHORIZATION, admin.bearer()));
	}

	@Test
	void anEntryShowsWhoDidWhatAndWhatChanged() throws Exception {
		entry("THING_DONE", "one", "2021-05-03T08:00:00Z");
		read("actorId=" + actor.id()).andExpect(status().isOk())
			.andExpect(jsonPath("$.items.length()").value(1))
			.andExpect(jsonPath("$.items[0].actorType").value("STAFF"))
			.andExpect(jsonPath("$.items[0].actor.name").value("Test Staff"))
			.andExpect(jsonPath("$.items[0].action").value("THING_DONE"))
			.andExpect(jsonPath("$.items[0].targetId").value("one"))
			.andExpect(jsonPath("$.items[0].before").doesNotExist())
			.andExpect(jsonPath("$.items[0].after.a.b").value(1))
			.andExpect(jsonPath("$.items[0].reason").value("why"))
			.andExpect(jsonPath("$.items[0].ip").value("10.1.2.3"))
			.andExpect(jsonPath("$.items[0].correlationId").value("c-1"))
			.andExpect(jsonPath("$.items[0].at").value("2021-05-03T08:00:00Z"));
	}

	@Test
	void filtersNarrowTheListDown() throws Exception {
		String mine = "actorId=" + actor.id();
		entry("CASE_TAKEN", "one", "2021-05-03T20:59:59Z");
		entry("CASE_CLOSED", "two", "2021-05-03T21:00:00Z");
		entry("CASES_COUNTED", "two", "2021-05-05T10:00:00Z");
		read(mine).andExpect(jsonPath("$.items[*].action", Matchers.contains("CASES_COUNTED", "CASE_CLOSED", "CASE_TAKEN")));
		read(mine + "&action=CASE").andExpect(jsonPath("$.items[*].action", Matchers.contains("CASE_CLOSED", "CASE_TAKEN")));
		read(mine + "&action=CASE_TAKEN").andExpect(jsonPath("$.items.length()").value(1));
		read(mine + "&targetId=two").andExpect(jsonPath("$.items.length()").value(2));
		read(mine + "&targetType=OTHER").andExpect(jsonPath("$.items").isEmpty());
		// Days in Addis Ababa begin at 21:00 UTC.
		read(mine + "&to=2021-05-03").andExpect(jsonPath("$.items[*].action", Matchers.contains("CASE_TAKEN")));
		read(mine + "&from=2021-05-04&to=2021-05-04")
			.andExpect(jsonPath("$.items[*].action", Matchers.contains("CASE_CLOSED")));
	}

	/** Entries of the same moment included. */
	@Test
	void pagesNeitherRepeatNorSkip() throws Exception {
		for (int i = 0; i < 5; i++) {
			entry("PAGE_TURNED", "t" + i, i < 2 ? "2021-05-02T08:00:00Z" : "2021-05-03T08:00:00Z");
		}
		String filter = "limit=2&actorId=" + actor.id();
		String first = read(filter).andExpect(jsonPath("$.items[*].targetId", Matchers.contains("t4", "t3")))
			.andReturn().getResponse().getContentAsString();
		String second = read(filter + "&cursor=" + JsonPath.read(first, "$.nextCursor"))
			.andExpect(jsonPath("$.items[*].targetId", Matchers.contains("t2", "t1")))
			.andReturn().getResponse().getContentAsString();
		read(filter + "&cursor=" + JsonPath.read(second, "$.nextCursor"))
			.andExpect(jsonPath("$.items[*].targetId", Matchers.contains("t0")))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
	}

	@Test
	void theSystemHasNoName() throws Exception {
		String target = UUID.randomUUID().toString();
		db.execute("INSERT INTO admin.audit_logs (actor_type, action, target_id) VALUES ('SYSTEM', 'NIGHT_WORK', ?)", target);
		read("targetId=" + target).andExpect(jsonPath("$.items[0].actorType").value("SYSTEM"))
			.andExpect(jsonPath("$.items[0].actor").doesNotExist());
	}

	@Test
	void senselessFiltersAreRefused() throws Exception {
		LocalDate day = LocalDate.of(2021, 5, 3);
		for (String filter : new String[] { "from=" + day + "&to=" + day.minusDays(1), "action=drop%25", "cursor=x",
				"actorId=x", "from=yesterday" }) {
			read(filter).andExpect(status().isBadRequest());
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATIONS_MANAGER", "SUPPORT_AGENT", "FINANCE_OFFICER", "FINANCE_APPROVER", "SAFETY_OFFICER",
			"ANALYST", "VERIFICATION_OFFICER" })
	void onlyThePlatformAdministratorReadsIt(String role) throws Exception {
		mvc.perform(get("/admin/v1/audit-logs").header(HttpHeaders.AUTHORIZATION, staff.staffToken(role)))
			.andExpect(status().isForbidden());
	}

}
