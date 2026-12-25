package com.condoride.api.identity;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Staff accounts, roles, resets, the must-change gate and the rules that keep one administrator. */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class StaffManagementTests {

	private static final String STAFF = "/admin/v1/staff";

	private static final String NEW_PASSWORD = "a much better password";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	StaffTokens staffTokens;

	Staff admin;

	@BeforeEach
	void setUp() {
		staffTokens = new StaffTokens(db, tokens);
		admin = staffTokens.staff("PLATFORM_ADMIN");
	}

	@Test
	void aNewAccountMustChangeItsTemporaryPasswordBeforeAnythingElse(CapturedOutput output) throws Exception {
		String email = email();
		String created = body(as(admin, "POST", STAFF, newStaff(email, "OPERATIONS_MANAGER")).andExpect(status().isCreated())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(jsonPath("$.staff.email").value(email))
			.andExpect(jsonPath("$.staff.status").value("ACTIVE"))
			.andExpect(jsonPath("$.staff.mfaEnrolled").value(false))
			.andExpect(jsonPath("$.staff.lastSignedInAt").doesNotExist())
			.andExpect(jsonPath("$.staff.roles[0].role").value("OPERATIONS_MANAGER")));
		String id = JsonPath.read(created, "$.staff.id");
		String temporary = JsonPath.read(created, "$.temporaryPassword");
		assertThat(temporary).hasSizeGreaterThanOrEqualTo(20);

		String session = signIn(email, temporary);
		assertThat(JsonPath.<Boolean>read(session, "$.staff.mustChangePassword")).isTrue();
		String bearer = "Bearer " + JsonPath.<String>read(session, "$.accessToken");
		send(bearer, "GET", "/admin/v1/me", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.mustChangePassword").value(true));
		for (String path : List.of("/admin/v1/places", "/admin/v1/routes", "/admin/v1/vehicles", STAFF, "/admin/v1/me/",
				"/admin/v1/nothing-here")) {
			send(bearer, "GET", path, null).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"))
				.andExpect(jsonPath("$.detail", containsString("temporary password")));
		}
		send(bearer, "POST", "/admin/v1/routes", "{}").andExpect(status().isForbidden());

		send(bearer, "POST", "/admin/v1/me/password", change(temporary, NEW_PASSWORD)).andExpect(status().isNoContent());
		send(bearer, "GET", "/admin/v1/places", null).andExpect(status().isOk());
		send(bearer, "GET", "/admin/v1/me", null).andExpect(jsonPath("$.mustChangePassword").value(false));
		login(email, temporary).andExpect(status().isUnauthorized());
		login(email, NEW_PASSWORD).andExpect(status().isOk());

		assertThat(auditActions(id)).contains("STAFF_USER_CREATED", "STAFF_PASSWORD_CHANGED");
		assertNowhere(temporary, output);
		assertNowhere(NEW_PASSWORD, output);
	}

	@Test
	void signOutWorksWithATemporaryPassword() throws Exception {
		Staff person = staffTokens.staff("ANALYST");
		db.execute("UPDATE identity.staff_users SET must_change_password = true WHERE id = ?", person.id());
		as(person, "POST", "/admin/v1/auth/logout", null).andExpect(status().isNoContent());
	}

	@Test
	void onlyAGlobalPlatformAdminManagesStaff() throws Exception {
		Staff target = staffTokens.staff("ANALYST");
		Staff other = staffTokens.staff("OPERATIONS_MANAGER", "VERIFICATION_OFFICER");
		// The token still says PLATFORM_ADMIN, the database no longer does.
		Staff former = staffTokens.staff("PLATFORM_ADMIN");
		db.execute("DELETE FROM identity.staff_role_assignments WHERE staff_id = ?", former.id());
		Staff scoped = staffTokens.staff("PLATFORM_ADMIN");
		db.execute("UPDATE identity.staff_role_assignments SET scope_type = 'COMMUNITY', scope_id = ? WHERE staff_id = ?",
				UUID.randomUUID(), scoped.id());
		String one = STAFF + "/" + target.id();
		for (Staff caller : List.of(other, former, scoped)) {
			as(caller, "GET", STAFF, null).andExpect(status().isForbidden());
			as(caller, "GET", one, null).andExpect(status().isForbidden());
			as(caller, "POST", STAFF, newStaff(email(), "ANALYST")).andExpect(status().isForbidden());
			as(caller, "PUT", one + "/roles", "[]").andExpect(status().isForbidden());
			for (String action : List.of("disable", "enable", "revoke-sessions", "reset-mfa", "reset-password")) {
				as(caller, "POST", one + "/" + action, null).andExpect(status().isForbidden());
			}
		}
		as(target, "GET", "/admin/v1/me", null).andExpect(status().isOk());
	}

	@Test
	void theListShowsEveryAccountWithItsRoles() throws Exception {
		Staff person = staffTokens.staff("ANALYST", "SUPPORT_AGENT");
		String list = body(as(admin, "GET", STAFF, null).andExpect(status().isOk()));
		assertThat(JsonPath.<List<String>>read(list, "$[?(@.id=='" + person.id() + "')].roles[*].role"))
			.containsExactly("ANALYST", "SUPPORT_AGENT");
		as(admin, "GET", STAFF + "/" + person.id(), null).andExpect(jsonPath("$.fullName").value("Test Staff"));
		as(admin, "GET", STAFF + "/" + UUID.randomUUID(), null).andExpect(status().isNotFound());
	}

	@Test
	void requestsAreValidated() throws Exception {
		String email = email();
		as(admin, "POST", STAFF, newStaff(email, "ANALYST")).andExpect(status().isCreated());
		as(admin, "POST", STAFF, newStaff(email.toUpperCase(), "ANALYST")).andExpect(status().isConflict())
			.andExpect(jsonPath("$.errors[0].field").value("email"));
		as(admin, "POST", STAFF, "{\"email\":\"" + email() + "\",\"fullName\":\"X\",\"roles\":["
				+ "{\"role\":\"ANALYST\",\"scopeType\":\"COMMUNITY\"},"
				+ "{\"role\":\"PLATFORM_ADMIN\",\"scopeType\":\"COMMUNITY\",\"scopeId\":\"" + UUID.randomUUID() + "\"}]}")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("roles[0].scopeId"))
			.andExpect(jsonPath("$.errors[1].field").value("roles[1].scopeType"));
		as(admin, "PUT", STAFF + "/" + staffTokens.staff("ANALYST").id() + "/roles",
				"[" + role("ANALYST") + "," + role("ANALYST") + "]")
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("[1]"));
	}

	@Test
	void aRoleChangeEndsThePersonsSessions() throws Exception {
		Staff person = staffTokens.staff("ANALYST");
		String roles = STAFF + "/" + person.id() + "/roles";
		as(admin, "PUT", roles, "[" + role("ANALYST") + "]").andExpect(status().isOk());
		as(person, "GET", "/admin/v1/me", null).andExpect(status().isOk());
		as(admin, "PUT", roles, "[" + role("SAFETY_OFFICER") + "]").andExpect(status().isOk())
			.andExpect(jsonPath("$.roles.length()").value(1))
			.andExpect(jsonPath("$.roles[0].role").value("SAFETY_OFFICER"));
		as(person, "GET", "/admin/v1/me", null).andExpect(status().isUnauthorized());
		assertThat(auditActions(person.id().toString())).containsExactly("STAFF_ROLES_CHANGED");
	}

	@Test
	void disableEndsTheSessionsAndEnableDoesNotBringThemBack() throws Exception {
		Staff person = staffTokens.staff("ANALYST");
		String one = STAFF + "/" + person.id();
		as(admin, "POST", one + "/disable", null).andExpect(jsonPath("$.status").value("DISABLED"));
		as(admin, "POST", one + "/disable", null).andExpect(status().isOk());
		as(person, "GET", "/admin/v1/me", null).andExpect(status().isUnauthorized());
		as(admin, "POST", one + "/enable", null).andExpect(jsonPath("$.status").value("ACTIVE"));
		as(person, "GET", "/admin/v1/me", null).andExpect(status().isUnauthorized());
		assertThat(auditActions(person.id().toString())).containsExactly("STAFF_USER_DISABLED", "STAFF_USER_ENABLED");
	}

	@Test
	void resetsEndSessionsAndHalfFinishedSignIns() throws Exception {
		String email = email();
		String created = body(as(admin, "POST", STAFF, newStaff(email, "ANALYST")));
		String one = STAFF + "/" + JsonPath.read(created, "$.staff.id");
		String password = JsonPath.read(created, "$.temporaryPassword");
		String bearer = "Bearer " + JsonPath.<String>read(signIn(email, password), "$.accessToken");
		String halfFinished = JsonPath.read(body(login(email, password).andExpect(jsonPath("$.mfaEnrolled").value(true))),
				"$.mfaToken");

		as(admin, "POST", one + "/reset-mfa", null).andExpect(status().isOk())
			.andExpect(jsonPath("$.mfaEnrolled").value(false));
		send(bearer, "GET", "/admin/v1/me", null).andExpect(status().isUnauthorized());
		send(null, "POST", "/admin/v1/auth/mfa/enrol", "{\"mfaToken\":\"" + halfFinished + "\"}")
			.andExpect(status().isUnauthorized());

		bearer = "Bearer " + JsonPath.<String>read(signIn(email, password), "$.accessToken");
		String reset = JsonPath.read(body(as(admin, "POST", one + "/reset-password", null).andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))), "$.temporaryPassword");
		assertThat(reset).isNotEqualTo(password);
		send(bearer, "GET", "/admin/v1/me", null).andExpect(status().isUnauthorized());
		login(email, password).andExpect(status().isUnauthorized());
		login(email, reset).andExpect(status().isOk());

		as(admin, "POST", one + "/revoke-sessions", null).andExpect(status().isOk());
	}

	@Test
	void administratorsCannotActOnThemselves() throws Exception {
		String self = STAFF + "/" + admin.id();
		as(admin, "PUT", self + "/roles", "[]").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		for (String action : List.of("disable", "reset-mfa", "reset-password")) {
			as(admin, "POST", self + "/" + action, null).andExpect(status().isConflict());
		}
		as(admin, "GET", STAFF, null).andExpect(status().isOk());
		as(admin, "POST", self + "/revoke-sessions", null).andExpect(status().isOk());
		as(admin, "GET", STAFF, null).andExpect(status().isUnauthorized());
	}

	@Test
	void twoAdministratorsRemovingEachOtherLeaveOne() throws Exception {
		for (int round = 0; round < 8; round++) {
			db.execute("UPDATE identity.staff_users SET status = 'DISABLED'");
			Staff a = staffTokens.staff("PLATFORM_ADMIN");
			Staff b = staffTokens.staff("PLATFORM_ADMIN");
			boolean demote = round % 2 == 0;
			List<Integer> results = together(() -> remove(a, b, demote), () -> remove(b, a, false));
			assertThat(results).containsOnlyOnce(200);
			assertThat(db.fetchValue("SELECT count(*) FROM identity.staff_users u JOIN identity.staff_role_assignments r "
					+ "ON r.staff_id = u.id WHERE u.status = 'ACTIVE' AND r.role = 'PLATFORM_ADMIN'"))
				.isEqualTo(1L);
		}
	}

	@Test
	void thePasswordChangeChecksTheCurrentPasswordAndEndsOtherSessions() throws Exception {
		String email = email();
		String created = body(as(admin, "POST", STAFF, newStaff(email, "ANALYST")));
		String password = JsonPath.read(created, "$.temporaryPassword");
		UUID id = UUID.fromString(JsonPath.read(created, "$.staff.id"));
		String bearer = "Bearer " + JsonPath.<String>read(signIn(email, password), "$.accessToken");
		UUID otherSession = UUID.randomUUID();
		db.execute("INSERT INTO identity.staff_sessions (id, staff_id, expires_at) VALUES (?, ?, now() + interval '8 hours')",
				otherSession, id);
		String other = "Bearer " + tokens.issueForStaff(id, otherSession, List.of("ANALYST")).value();

		change(bearer, "not the password", NEW_PASSWORD, "currentPassword");
		change(bearer, password, password, "newPassword");
		change(bearer, password, "elevenchars", "newPassword");
		send(other, "GET", "/admin/v1/me", null).andExpect(status().isOk());
		send(bearer, "POST", "/admin/v1/me/password", change(password, NEW_PASSWORD)).andExpect(status().isNoContent());
		send(bearer, "GET", "/admin/v1/me", null).andExpect(status().isOk());
		send(other, "GET", "/admin/v1/me", null).andExpect(status().isUnauthorized());

		change(bearer, "guess number one", "another password", "currentPassword");
		change(bearer, "guess number two", "another password", "currentPassword");
		send(bearer, "POST", "/admin/v1/me/password", change("guess number three", "another password"))
			.andExpect(status().isTooManyRequests());
		assertThat(auditActions(id.toString())).contains("STAFF_PASSWORD_CHANGE_FAILED");
	}

	// --- helpers

	private int remove(Staff by, Staff target, boolean demote) throws Exception {
		return (demote ? as(by, "PUT", STAFF + "/" + target.id() + "/roles", "[]")
				: as(by, "POST", STAFF + "/" + target.id() + "/disable", null)).andReturn().getResponse().getStatus();
	}

	/** Enrols MFA when needed and returns the session JSON. */
	private String signIn(String email, String password) throws Exception {
		String mfaToken = JsonPath.read(body(login(email, password).andExpect(status().isOk())), "$.mfaToken");
		String secret = JsonPath.read(body(send(null, "POST", "/admin/v1/auth/mfa/enrol",
				"{\"mfaToken\":\"" + mfaToken + "\"}").andExpect(status().isOk())), "$.secret");
		String code = StaffSignInTests.totp(secret, Math.floorDiv(Instant.now().getEpochSecond(), 30));
		return body(send(null, "POST", "/admin/v1/auth/mfa/enrol/confirm",
				"{\"mfaToken\":\"" + mfaToken + "\",\"code\":\"" + code + "\"}").andExpect(status().isOk()));
	}

	private ResultActions login(String email, String password) throws Exception {
		return send(null, "POST", "/admin/v1/auth/login",
				"{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
	}

	private void change(String bearer, String current, String next, String wrongField) throws Exception {
		send(bearer, "POST", "/admin/v1/me/password", change(current, next)).andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value(wrongField));
	}

	private static String change(String current, String next) {
		return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
	}

	private ResultActions as(Staff caller, String method, String path, String json) throws Exception {
		return send(caller.bearer(), method, path, json);
	}

	private ResultActions send(String bearer, String method, String path, String json) throws Exception {
		var request = request(HttpMethod.valueOf(method), path);
		if (bearer != null) {
			request.header(HttpHeaders.AUTHORIZATION, bearer);
		}
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	private void assertNowhere(String secret, CapturedOutput output) {
		assertThat(output.getAll()).doesNotContain(secret);
		assertThat(db.fetchValue("SELECT count(*) FROM admin.audit_logs a WHERE a::text LIKE ?", "%" + secret + "%"))
			.isEqualTo(0L);
	}

	private List<String> auditActions(String staffId) {
		return db.resultQuery("SELECT action FROM admin.audit_logs WHERE target_id = ? ORDER BY id", staffId)
			.fetch(0, String.class);
	}

	@SafeVarargs
	private static <T> List<T> together(Callable<T>... calls) throws Exception {
		try (var pool = Executors.newFixedThreadPool(calls.length)) {
			return pool.invokeAll(List.of(calls)).stream().map(future -> future.resultNow()).toList();
		}
	}

	private static String newStaff(String email, String role) {
		return "{\"email\":\"" + email + "\",\"fullName\":\"New Person\",\"roles\":[" + role(role) + "]}";
	}

	private static String role(String role) {
		return "{\"role\":\"" + role + "\",\"scopeType\":\"GLOBAL\"}";
	}

	private static String email() {
		return "new-" + UUID.randomUUID() + "@condoride.test";
	}

	private static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString();
	}

}
