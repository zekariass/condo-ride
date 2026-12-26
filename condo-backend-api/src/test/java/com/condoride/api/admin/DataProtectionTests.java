package com.condoride.api.admin;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.time.TimeConfig;
import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Requests about personal data and the register of breaches (API specification §2.9.16, REG-08). */
@IntegrationTest
class DataProtectionTests {

	private static final String REQUESTS = "/admin/v1/data-requests";

	private static final String BREACHES = "/admin/v1/data-breaches";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private StaffTokens staff;

	private Staff admin;

	private Staff support;

	private LocalDate today;

	@BeforeEach
	void setUp() {
		db.execute("DELETE FROM admin.data_requests");
		db.execute("DELETE FROM admin.data_breaches");
		staff = new StaffTokens(db, tokens);
		admin = staff.staff("PLATFORM_ADMIN");
		support = staff.staff("SUPPORT_AGENT");
		today = LocalDate.now(TimeConfig.ADDIS_ABABA);
	}

	private ResultActions send(Staff who, MockHttpServletRequestBuilder request, String json) throws Exception {
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, who.bearer())
			.header("Idempotency-Key", UUID.randomUUID().toString())
			.contentType(MediaType.APPLICATION_JSON)
			.content(json));
	}

	private ResultActions read(Staff who, String path) throws Exception {
		return mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, who.bearer()));
	}

	private static String id(ResultActions result) throws Exception {
		return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
	}

	private ResultActions add(LocalDate received, String summary) throws Exception {
		return send(support, post(REQUESTS), """
				{"kind":"DELETION","receivedOn":"%s","caseCode":"SC-7F2KD","summary":"%s"}""".formatted(received, summary));
	}

	private ResultActions answer(String id, String status, String outcome) throws Exception {
		return send(support, post(REQUESTS + "/" + id + "/answer"),
				"{\"status\":\"%s\",\"outcome\":\"%s\"}".formatted(status, outcome));
	}

	private static String breach(Instant knownSince, String more) {
		return "{\"knownSince\":\"%s\",\"whatHappened\":\"File sent to the wrong address\",\"affected\":\"14 drivers\"%s}"
			.formatted(knownSince, more);
	}

	private ResultActions change(String id, int version, String entry, boolean close) throws Exception {
		return send(admin, put(BREACHES + "/" + id),
				"{\"version\":%d,\"entry\":%s,\"close\":%s}".formatted(version, entry, close));
	}

	@Test
	void aRequestIsWrittenDownAndAnswered() throws Exception {
		String later = id(add(today, "Wants a copy"));
		String id = id(add(today.minusDays(28), " Wants the account deleted ")
			.andExpect(jsonPath("$.status").value("OPEN"))
			.andExpect(jsonPath("$.summary").value("Wants the account deleted"))
			.andExpect(jsonPath("$.dueOn").value(today.plusDays(2).toString()))
			.andExpect(jsonPath("$.createdBy.name").value("Test Staff")));
		read(support, REQUESTS).andExpect(jsonPath("$.items[*].id", Matchers.contains(id, later)));
		String page = read(support, REQUESTS + "?limit=1").andReturn().getResponse().getContentAsString();
		read(support, REQUESTS + "?limit=1&cursor=" + JsonPath.read(page, "$.nextCursor"))
			.andExpect(jsonPath("$.items[*].id", Matchers.contains(later)))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());

		answer(id, "OPEN", "Not yet").andExpect(status().isBadRequest());
		answer(id, "DONE", " Account deleted ").andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("DONE"))
			.andExpect(jsonPath("$.outcome").value("Account deleted"))
			.andExpect(jsonPath("$.closedBy.id").value(support.id().toString()));
		answer(id, "REFUSED", "Changed my mind").andExpect(status().isConflict());
		answer(UUID.randomUUID().toString(), "DONE", "Done").andExpect(status().isNotFound());
		read(admin, REQUESTS).andExpect(jsonPath("$.items[*].id", Matchers.contains(later)));
		read(admin, REQUESTS + "?open=false").andExpect(jsonPath("$.items[*].id", Matchers.contains(id)));
		// What the person wanted is not copied to the audit log, which is kept.
		assertThat(db.fetchValues("SELECT action || coalesce(before::text, '') || after::text FROM admin.audit_logs "
				+ "WHERE target_id = '" + id + "' ORDER BY id"))
			.hasSize(2)
			.allSatisfy(entry -> assertThat(entry.toString()).startsWith("DATA_REQUEST_").doesNotContain("ccount"));
	}

	@Test
	void whatDoesNotBelongInTheLogIsRefused() throws Exception {
		for (String number : new String[] { "0911234567", "+251 911 23 45 67", "ID 1234 5678 9012" }) {
			add(today, "Call back on " + number).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("summary"));
		}
		id(add(today, "Trips from 2026-12-01 to 2026-12-28, 14 of them"));
		add(today.plusDays(1), "Tomorrow").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("receivedOn"));
		send(support, post(REQUESTS), "{\"kind\":\"COPY\",\"receivedOn\":\"%s\",\"caseCode\":\"7F2\",\"summary\":\"x\"}"
			.formatted(today)).andExpect(status().isBadRequest());
	}

	@Test
	void aBreachIsClosedOnlyWhenAllIsOnRecord() throws Exception {
		Instant known = Instant.now().minus(20, ChronoUnit.HOURS).truncatedTo(ChronoUnit.SECONDS);
		String id = id(send(admin, post(BREACHES), breach(known, ""))
			.andExpect(jsonPath("$.tellBy").value(known.plus(72, ChronoUnit.HOURS).toString()))
			.andExpect(jsonPath("$.version").value(0)));
		change(id, 0, breach(known, ""), true).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[*].field",
					Matchers.containsInAnyOrder("authorityToldAt", "peopleToldAt", "measures")));

		String told = ",\"measures\":\"Receiver deleted it\",\"authorityToldAt\":\"%s\"".formatted(known.plusSeconds(3600));
		change(id, 0, breach(known, told), false).andExpect(status().isOk())
			.andExpect(jsonPath("$.version").value(1))
			.andExpect(jsonPath("$.closedAt").doesNotExist());
		change(id, 0, breach(known, told), false).andExpect(status().isConflict());
		change(id, 1, breach(known, told + ",\"peopleToldAt\":\"%s\",\"peopleNotTold\":\"No harm\"".formatted(known)), true)
			.andExpect(status().isBadRequest());
		change(id, 1, breach(known, told + ",\"peopleNotTold\":\"No harm\""), true).andExpect(status().isOk())
			.andExpect(jsonPath("$.closedBy.id").value(admin.id().toString()));
		change(id, 2, breach(known, told), false).andExpect(status().isConflict());
		read(admin, BREACHES).andExpect(jsonPath("$.items[*].id", Matchers.contains(id)));
		assertThat(db.fetchValues("SELECT action FROM admin.audit_logs WHERE target_id = '" + id + "' ORDER BY id"))
			.isEqualTo(java.util.List.of("DATA_BREACH_ADDED", "DATA_BREACH_CHANGED", "DATA_BREACH_CLOSED"));
	}

	@Test
	void timesOfABreachMakeSense() throws Exception {
		Instant now = Instant.now();
		send(admin, post(BREACHES), breach(now.plusSeconds(3600), "")).andExpect(status().isBadRequest());
		send(admin, post(BREACHES), breach(now, ",\"authorityToldAt\":\"%s\"".formatted(now.minusSeconds(3600))))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("authorityToldAt"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATIONS_MANAGER", "FINANCE_OFFICER", "FINANCE_APPROVER", "SAFETY_OFFICER", "ANALYST",
			"VERIFICATION_OFFICER" })
	void othersSeeNeither(String role) throws Exception {
		Staff other = staff.staff(role);
		read(other, REQUESTS).andExpect(status().isForbidden());
		read(other, BREACHES).andExpect(status().isForbidden());
	}

	@Test
	void breachesAreNotForTheSupportDesk() throws Exception {
		read(support, BREACHES).andExpect(status().isForbidden());
		send(support, post(BREACHES), breach(Instant.now(), "")).andExpect(status().isForbidden());
		send(support, put(BREACHES + "/" + UUID.randomUUID()),
				"{\"version\":0,\"entry\":%s,\"close\":false}".formatted(breach(Instant.now(), "")))
			.andExpect(status().isForbidden());
	}

}
