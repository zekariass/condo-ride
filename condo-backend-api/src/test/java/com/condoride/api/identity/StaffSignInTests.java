package com.condoride.api.identity;

import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.condoride.api.IntegrationTest;
import com.condoride.api.identity.application.StaffAccess;
import com.condoride.api.identity.application.StaffAccounts;
import com.condoride.api.identity.application.StaffRole;
import com.condoride.api.identity.application.StaffRoleAssignment;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.jooq.admin.Tables.AUDIT_LOGS;
import static com.condoride.jooq.identity.Tables.STAFF_SESSIONS;
import static com.condoride.jooq.identity.Tables.STAFF_USERS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Staff realm: password, TOTP enrolment and verification, sessions and audit (technical design §20.1). */
@IntegrationTest
class StaffSignInTests {

	private static final String PASSWORD = "correct horse battery";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	StaffAccounts accounts;

	@Autowired
	StaffAccess access;

	/** All MockMvc requests share one IP, so the per-IP limits would add up across tests. */
	@BeforeEach
	void clearRateLimits() {
		redis.delete(redis.keys("rl:staff:*"));
	}

	@Test
	void firstSignInEnrolsMfaThenOpensASession() throws Exception {
		Staff staff = newStaff(List.of(StaffRoleAssignment.global(StaffRole.OPERATIONS_MANAGER),
				StaffRoleAssignment.community(StaffRole.SUPPORT_AGENT, UUID.randomUUID())));

		String login = login(staff.email(), PASSWORD).andExpect(status().isOk())
			.andExpect(jsonPath("$.mfaEnrolled").value(false))
			.andExpect(jsonPath("$.mfaTokenExpiresAt").exists())
			.andExpect(jsonPath("$.accessToken").doesNotExist())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andReturn().getResponse().getContentAsString();
		String mfaToken = JsonPath.read(login, "$.mfaToken");

		// Without enrolment, verify is refused.
		mfaVerify(mfaToken, "123456").andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_REQUIRED"));

		String enrolment = postJson("/admin/v1/auth/mfa/enrol", "{\"mfaToken\":\"" + mfaToken + "\"}")
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		String secret = JsonPath.read(enrolment, "$.secret");
		assertThat(secret).matches("^[A-Z2-7]{32}$");
		assertThat(JsonPath.<String>read(enrolment, "$.otpauthUri"))
			.startsWith("otpauth://totp/Condo%20Ride:" + staff.email().replace("@", "%40") + "?secret=" + secret)
			.contains("issuer=Condo%20Ride", "algorithm=SHA1", "digits=6", "period=30");

		String session = confirm(mfaToken, totp(secret, currentStep())).andExpect(status().isOk())
			.andExpect(jsonPath("$.staff.id").value(staff.id().toString()))
			.andExpect(jsonPath("$.staff.email").value(staff.email()))
			.andExpect(jsonPath("$.staff.roles.length()").value(2))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andReturn().getResponse().getContentAsString();

		mvc.perform(get("/admin/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.id").value(staff.id().toString()))
			.andExpect(jsonPath("$.fullName").value("Test Staff"))
			.andExpect(jsonPath("$.roles[0].role").value("OPERATIONS_MANAGER"))
			.andExpect(jsonPath("$.roles[0].scopeType").value("GLOBAL"))
			.andExpect(jsonPath("$.roles[1].role").value("SUPPORT_AGENT"))
			.andExpect(jsonPath("$.roles[1].scopeType").value("COMMUNITY"))
			.andExpect(jsonPath("$.roles[1].scopeId").exists());

		// The mfaToken was single-use.
		confirm(mfaToken, totp(secret, currentStep() + 1)).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

		var row = db.selectFrom(STAFF_USERS).where(STAFF_USERS.ID.eq(staff.id())).fetchOne();
		assertThat(row.getMfaEnrolledAt()).isNotNull();
		assertThat(row.getTotpSecretEnc()).isNotNull();
		// version byte + 12-byte nonce + 20-byte secret + 16-byte GCM tag
		assertThat(row.getTotpSecretEnc()).hasSize(49);
		assertThat(auditActions(staff.id())).contains("STAFF_USER_CREATED", "STAFF_MFA_ENROLLED", "STAFF_SIGNED_IN");

		// Enrolling again is refused.
		String again = JsonPath.read(login(staff.email(), PASSWORD).andExpect(jsonPath("$.mfaEnrolled").value(true))
			.andReturn().getResponse().getContentAsString(), "$.mfaToken");
		postJson("/admin/v1/auth/mfa/enrol", "{\"mfaToken\":\"" + again + "\"}").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
	}

	@Test
	void anUnknownEmailAndAWrongPasswordGiveTheSameError() throws Exception {
		Staff staff = newStaff(List.of());
		String wrongPassword = login(staff.email(), "not the password at all").andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
			.andReturn().getResponse().getContentAsString();
		String unknown = login("nobody-" + UUID.randomUUID() + "@condoride.test", PASSWORD)
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
			.andReturn().getResponse().getContentAsString();
		assertThat(withoutCorrelationId(unknown)).isEqualTo(withoutCorrelationId(wrongPassword));
		assertThat(db.fetchCount(AUDIT_LOGS, AUDIT_LOGS.ACTION.eq("STAFF_SIGN_IN_FAILED")
			.and(AUDIT_LOGS.TARGET_ID.eq(staff.id().toString()))
			.and(AUDIT_LOGS.REASON.eq("WRONG_PASSWORD")))).isEqualTo(1);
	}

	@Test
	void aDisabledAccountIsRefusedOnlyAfterTheRightPassword() throws Exception {
		Staff staff = newStaff(List.of());
		db.update(STAFF_USERS).set(STAFF_USERS.STATUS, "DISABLED").where(STAFF_USERS.ID.eq(staff.id())).execute();
		login(staff.email(), "not the password at all").andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		login(staff.email(), PASSWORD).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
	}

	@Test
	void disablingAnAccountEndsItsSessions() throws Exception {
		Staff staff = newStaff(List.of());
		String session = enrolAndSignIn(staff);
		mvc.perform(get("/admin/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(session))).andExpect(status().isOk());
		db.update(STAFF_USERS).set(STAFF_USERS.STATUS, "DISABLED").where(STAFF_USERS.ID.eq(staff.id())).execute();
		mvc.perform(get("/admin/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void fiveWrongCodesKillTheMfaToken() throws Exception {
		Staff staff = newStaff(List.of());
		String secret = enrol(staff);
		String mfaToken = mfaToken(staff);
		long step = currentStep();
		String wrong = wrongCode(secret, step);
		for (int remaining = 4; remaining >= 0; remaining--) {
			mfaVerify(mfaToken, wrong).andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("MFA_INVALID"))
				.andExpect(jsonPath("$.attemptsRemaining").value(remaining));
		}
		mfaVerify(mfaToken, totp(secret, step + 1)).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		assertThat(db.fetchCount(AUDIT_LOGS, AUDIT_LOGS.TARGET_ID.eq(staff.id().toString())
			.and(AUDIT_LOGS.REASON.eq("MFA_ATTEMPTS_EXHAUSTED")))).isEqualTo(1);

		// A fresh password check gives a fresh token.
		mfaVerify(mfaToken(staff), totp(secret, step + 1)).andExpect(status().isOk());
	}

	@Test
	void aTotpCodeCannotBeReplayed() throws Exception {
		Staff staff = newStaff(List.of());
		String secret = enrol(staff);
		long used = db.fetchValue(STAFF_USERS.TOTP_LAST_STEP, STAFF_USERS.ID.eq(staff.id()));

		String mfaToken = mfaToken(staff);
		mfaVerify(mfaToken, totp(secret, used)).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("MFA_INVALID"))
			.andExpect(jsonPath("$.attemptsRemaining").value(4));
		// The next step's code (within the ±1 window) works once ...
		mfaVerify(mfaToken, totp(secret, used + 1)).andExpect(status().isOk());
		// ... and not a second time.
		mfaVerify(mfaToken(staff), totp(secret, used + 1)).andExpect(jsonPath("$.code").value("MFA_INVALID"));
	}

	@Test
	void logoutRevokesTheSession() throws Exception {
		Staff staff = newStaff(List.of());
		String session = enrolAndSignIn(staff);
		String auth = bearer(session);
		mvc.perform(post("/admin/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, auth))
			.andExpect(status().isNoContent());
		mvc.perform(get("/admin/v1/me").header(HttpHeaders.AUTHORIZATION, auth))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		mvc.perform(post("/admin/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, auth))
			.andExpect(status().isUnauthorized());
		assertThat(db.fetchValue(STAFF_SESSIONS.REVOKED_AT, STAFF_SESSIONS.STAFF_ID.eq(staff.id()))).isNotNull();
		assertThat(auditActions(staff.id())).contains("STAFF_SIGNED_OUT");
	}

	@Test
	void anExpiredSessionIsRejected() throws Exception {
		Staff staff = newStaff(List.of());
		String session = enrolAndSignIn(staff);
		db.update(STAFF_SESSIONS)
			.set(STAFF_SESSIONS.CREATED_AT, Instant.now().minusSeconds(3600))
			.set(STAFF_SESSIONS.EXPIRES_AT, Instant.now().minusSeconds(1))
			.where(STAFF_SESSIONS.STAFF_ID.eq(staff.id()))
			.execute();
		mvc.perform(get("/admin/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void staffAndUserTokensOnlyWorkInTheirOwnRealm() throws Exception {
		Staff staff = newStaff(List.of(StaffRoleAssignment.global(StaffRole.PLATFORM_ADMIN)));
		String session = enrolAndSignIn(staff);
		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
			.andExpect(status().isUnauthorized());
		mvc.perform(get("/admin/v1/me")).andExpect(status().isUnauthorized());
		// PhoneSignInTests.userTokensAreRejectedByTheStaffApi covers the other direction.
	}

	@Test
	void loginIsRateLimitedPerEmail() throws Exception {
		String email = "limited-" + UUID.randomUUID() + "@condoride.test";
		for (int i = 0; i < 10; i++) {
			login(email, PASSWORD).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		}
		login(email, PASSWORD).andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"))
			.andExpect(header().exists(HttpHeaders.RETRY_AFTER));
	}

	@Test
	void passwordsShorterThanTwelveCharactersAreRefused() {
		assertThatThrownBy(() -> accounts.create("short-" + UUID.randomUUID() + "@condoride.test", "Short", "elevenchars",
				List.of(), null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rolesAreCheckedPerCommunity() {
		UUID bole = UUID.randomUUID();
		Staff staff = newStaff(List.of(StaffRoleAssignment.community(StaffRole.OPERATIONS_MANAGER, bole),
				StaffRoleAssignment.global(StaffRole.ANALYST)));
		assertThat(access.hasRole(staff.id(), StaffRole.OPERATIONS_MANAGER, bole)).isTrue();
		assertThat(access.hasRole(staff.id(), StaffRole.OPERATIONS_MANAGER, UUID.randomUUID())).isFalse();
		assertThat(access.hasRole(staff.id(), StaffRole.ANALYST, UUID.randomUUID())).isTrue();
		assertThat(access.hasGlobalRole(staff.id(), StaffRole.OPERATIONS_MANAGER)).isFalse();
		assertThatThrownBy(() -> access.require(staff.id(), StaffRole.FINANCE_APPROVER, bole))
			.hasMessage("FORBIDDEN");
	}

	// --- helpers

	private Staff newStaff(List<StaffRoleAssignment> roles) {
		String email = "staff-" + UUID.randomUUID() + "@condoride.test";
		UUID id = accounts.create(email, "Test Staff", PASSWORD, roles, null);
		return new Staff(id, email);
	}

	/** Enrols MFA (which uses one time step) and returns the base32 secret. */
	private String enrol(Staff staff) throws Exception {
		String mfaToken = mfaToken(staff);
		String secret = JsonPath.read(postJson("/admin/v1/auth/mfa/enrol", "{\"mfaToken\":\"" + mfaToken + "\"}")
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(), "$.secret");
		confirm(mfaToken, totp(secret, currentStep())).andExpect(status().isOk());
		return secret;
	}

	/** Enrols MFA (which signs in) and returns the session JSON. */
	private String enrolAndSignIn(Staff staff) throws Exception {
		String mfaToken = mfaToken(staff);
		String secret = JsonPath.read(postJson("/admin/v1/auth/mfa/enrol", "{\"mfaToken\":\"" + mfaToken + "\"}")
			.andReturn().getResponse().getContentAsString(), "$.secret");
		return confirm(mfaToken, totp(secret, currentStep())).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
	}

	private String mfaToken(Staff staff) throws Exception {
		return JsonPath.read(login(staff.email(), PASSWORD).andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString(), "$.mfaToken");
	}

	private ResultActions login(String email, String password) throws Exception {
		return postJson("/admin/v1/auth/login", "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
	}

	private ResultActions confirm(String mfaToken, String code) throws Exception {
		return postJson("/admin/v1/auth/mfa/enrol/confirm",
				"{\"mfaToken\":\"" + mfaToken + "\",\"code\":\"" + code + "\"}");
	}

	private ResultActions mfaVerify(String mfaToken, String code) throws Exception {
		return postJson("/admin/v1/auth/mfa/verify", "{\"mfaToken\":\"" + mfaToken + "\",\"code\":\"" + code + "\"}");
	}

	private ResultActions postJson(String path, String json) throws Exception {
		return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private List<String> auditActions(UUID staffId) {
		return db.select(AUDIT_LOGS.ACTION)
			.from(AUDIT_LOGS)
			.where(AUDIT_LOGS.TARGET_ID.eq(staffId.toString()).or(AUDIT_LOGS.ACTOR_ID.eq(staffId)))
			.fetch(AUDIT_LOGS.ACTION);
	}

	private static String bearer(String sessionJson) {
		return "Bearer " + JsonPath.<String>read(sessionJson, "$.accessToken");
	}

	private static String withoutCorrelationId(String problemJson) {
		return problemJson.replaceAll("\"correlationId\":\"[^\"]*\"", "");
	}

	private static long currentStep() {
		return Math.floorDiv(Instant.now().getEpochSecond(), 30);
	}

	/** A code that matches none of the steps the server may accept around {@code step}. */
	private static String wrongCode(String secret, long step) throws Exception {
		List<String> valid = List.of(totp(secret, step - 1), totp(secret, step), totp(secret, step + 1),
				totp(secret, step + 2));
		for (int i = 0;; i++) {
			String candidate = "%06d".formatted(i);
			if (!valid.contains(candidate)) {
				return candidate;
			}
		}
	}

	/** RFC 6238, written independently of the server's implementation. */
	static String totp(String base32Secret, long step) throws Exception {
		Mac mac = Mac.getInstance("HmacSHA1");
		mac.init(new SecretKeySpec(base32Decode(base32Secret), "HmacSHA1"));
		byte[] hash = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
		int offset = hash[19] & 0xf;
		int value = (ByteBuffer.wrap(hash, offset, 4).getInt() & 0x7fffffff) % 1_000_000;
		return "%06d".formatted(value);
	}

	private static byte[] base32Decode(String value) {
		String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
		ByteBuffer out = ByteBuffer.allocate(value.length() * 5 / 8);
		int buffer = 0;
		int bits = 0;
		for (char c : value.toCharArray()) {
			buffer = (buffer << 5) | alphabet.indexOf(c);
			bits += 5;
			if (bits >= 8) {
				out.put((byte) (buffer >> (bits - 8)));
				bits -= 8;
			}
		}
		return out.array();
	}

	record Staff(UUID id, String email) {
	}

}
