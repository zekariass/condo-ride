package com.condoride.api.identity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.TestNumbers;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import static com.condoride.jooq.identity.Tables.CONSENTS;
import static com.condoride.jooq.identity.Tables.OTP_CHALLENGES;
import static com.condoride.jooq.identity.Tables.REFRESH_TOKENS;
import static com.condoride.jooq.identity.Tables.USERS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phone OTP sign-in, refresh rotation and the profile endpoints (technical design §20.1, API specification §2.1). */
@IntegrationTest
class PhoneSignInTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	AccessTokens accessTokens;

	@Test
	void firstSignInCreatesAPassengerAccountAndReturnsTokens() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String challengeId = requestCode(phone.typed(), device, "en").andExpect(status().isAccepted())
			.andExpect(jsonPath("$.codeLength").value(6))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andReturn().getResponse().getContentAsString().transform(body -> JsonPath.read(body, "$.challengeId"));

		String session = verify(challengeId, codeSentTo(phone), device, "en").andExpect(status().isOk())
			.andExpect(jsonPath("$.newUser").value(true))
			.andExpect(jsonPath("$.user.phone").value(phone.e164()))
			.andExpect(jsonPath("$.user.roles[0]").value("PASSENGER"))
			.andExpect(jsonPath("$.user.preferredLanguage").value("en"))
			.andExpect(jsonPath("$.user.timeDisplay").value("INTERNATIONAL"))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andReturn().getResponse().getContentAsString();

		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(session)))
			.andExpect(status().isOk())
			.andExpect(header().doesNotExist(HttpHeaders.ETAG))
			.andExpect(jsonPath("$.version").value(0))
			.andExpect(jsonPath("$.phone").value(phone.e164()))
			.andExpect(jsonPath("$.capabilities").isEmpty());

		UUID userId = UUID.fromString(JsonPath.read(session, "$.user.id"));
		assertThat(db.fetchCount(CONSENTS, CONSENTS.USER_ID.eq(userId))).isEqualTo(2);
		assertThat(db.fetchValue(USERS.PHONE_VERIFIED_AT, USERS.ID.eq(userId))).isNotNull();
	}

	@Test
	void signingInAgainFindsTheSameAccount() throws Exception {
		Phone phone = Phone.random();
		String first = signIn(phone, device());
		resetResendCooldown(phone);
		String second = signIn(phone, device());
		assertThat(JsonPath.<String>read(second, "$.user.id")).isEqualTo(JsonPath.read(first, "$.user.id"));
		assertThat(JsonPath.<Boolean>read(second, "$.newUser")).isFalse();
	}

	@Test
	void aWrongCodeCountsAttemptsAndTheFifthLocksTheCode() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String challengeId = challengeId(requestCode(phone.typed(), device, "am"));
		String code = codeSentTo(phone);
		String wrong = code.equals("000000") ? "111111" : "000000";

		verify(challengeId, wrong, device, "am").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("OTP_INVALID"))
			.andExpect(jsonPath("$.attemptsRemaining").value(4));
		for (int i = 0; i < 3; i++) {
			verify(challengeId, wrong, device, "am").andExpect(jsonPath("$.code").value("OTP_INVALID"));
		}
		verify(challengeId, wrong, device, "am").andExpect(jsonPath("$.code").value("OTP_ATTEMPTS_EXCEEDED"));
		// Even the right code no longer works.
		verify(challengeId, code, device, "am").andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
	}

	@Test
	void anExpiredCodeIsRejected() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String challengeId = challengeId(requestCode(phone.typed(), device, "am"));
		db.update(OTP_CHALLENGES)
			.set(OTP_CHALLENGES.EXPIRES_AT, Instant.now().minusSeconds(1))
			.where(OTP_CHALLENGES.ID.eq(UUID.fromString(challengeId)))
			.execute();
		verify(challengeId, codeSentTo(phone), device, "am").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
	}

	@Test
	void aCodeWorksOnlyOnTheDeviceThatRequestedIt() throws Exception {
		Phone phone = Phone.random();
		String challengeId = challengeId(requestCode(phone.typed(), device(), "am"));
		verify(challengeId, codeSentTo(phone), device(), "am").andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
	}

	@Test
	void aSecondCodeWithinTheResendWindowIsRateLimited() throws Exception {
		Phone phone = Phone.random();
		requestCode(phone.typed(), device(), "am").andExpect(status().isAccepted());
		requestCode(phone.typed(), device(), "am").andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"))
			.andExpect(header().exists(HttpHeaders.RETRY_AFTER));
	}

	@Test
	void onlyEthiopianMobileNumbersAreAccepted() throws Exception {
		requestCode("0111 234 567", device(), "am").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("phone"));
	}

	@Test
	void refreshRotatesTheTokenAndReuseRevokesTheWholeFamily() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String session = signIn(phone, device);
		String original = JsonPath.read(session, "$.refreshToken");

		String rotated = refresh(original, device).andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andReturn().getResponse().getContentAsString();
		String next = JsonPath.read(rotated, "$.refreshToken");
		assertThat(next).isNotEqualTo(original);
		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, bearer(rotated))).andExpect(status().isOk());
		String latest = refreshToken(refresh(next, device).andExpect(status().isOk()));

		// The successor was used, so replaying the old token looks like theft: it fails and ends the family.
		refresh(original, device).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		refresh(latest, device).andExpect(status().isUnauthorized());
	}

	@Test
	void aRetryWithinTheGraceWindowGetsAFreshTokenAndRetiresTheUnusedOne() throws Exception {
		String device = device();
		String session = signIn(Phone.random(), device);
		UUID userId = UUID.fromString(JsonPath.read(session, "$.user.id"));
		String original = JsonPath.read(session, "$.refreshToken");
		String lost = refreshToken(refresh(original, device).andExpect(status().isOk()));

		// The response carrying `lost` never reached the phone: it retries with the token it still has.
		String retried = refreshToken(refresh(original, device).andExpect(status().isOk()));
		assertThat(retried).isNotEqualTo(lost);
		assertThat(liveTokens(userId)).isEqualTo(1);

		// The unused token is dead; presenting it now means someone else holds it, so the family ends.
		refresh(lost, device).andExpect(status().isUnauthorized());
		refresh(retried, device).andExpect(status().isUnauthorized());
		assertThat(liveTokens(userId)).isZero();
	}

	@Test
	void aRetryAfterTheGraceWindowRevokesTheFamily() throws Exception {
		String device = device();
		String session = signIn(Phone.random(), device);
		UUID userId = UUID.fromString(JsonPath.read(session, "$.user.id"));
		String original = JsonPath.read(session, "$.refreshToken");
		String next = refreshToken(refresh(original, device).andExpect(status().isOk()));
		rotatedSecondsAgo(original, 61);

		refresh(original, device).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
		refresh(next, device).andExpect(status().isUnauthorized());
		assertThat(liveTokens(userId)).isZero();
	}

	@Test
	void aRetryFromAnotherDeviceRevokesTheFamily() throws Exception {
		String device = device();
		String session = signIn(Phone.random(), device);
		UUID userId = UUID.fromString(JsonPath.read(session, "$.user.id"));
		String original = JsonPath.read(session, "$.refreshToken");
		String next = refreshToken(refresh(original, device).andExpect(status().isOk()));

		refresh(original, device()).andExpect(status().isUnauthorized());
		refresh(next, device).andExpect(status().isUnauthorized());
		assertThat(liveTokens(userId)).isZero();
	}

	@Test
	void aRetryAfterTheSuccessorWasUsedRevokesTheFamily() throws Exception {
		String device = device();
		String session = signIn(Phone.random(), device);
		UUID userId = UUID.fromString(JsonPath.read(session, "$.user.id"));
		String original = JsonPath.read(session, "$.refreshToken");
		String next = refreshToken(refresh(original, device).andExpect(status().isOk()));
		String third = refreshToken(refresh(next, device).andExpect(status().isOk()));

		// Still inside the window, but `next` has been used: this is reuse, not a retry.
		refresh(original, device).andExpect(status().isUnauthorized());
		refresh(third, device).andExpect(status().isUnauthorized());
		assertThat(liveTokens(userId)).isZero();
	}

	@Test
	void concurrentRefreshesOfOneTokenLeaveExactlyOneLiveToken() throws Exception {
		String device = device();
		String session = signIn(Phone.random(), device);
		UUID userId = UUID.fromString(JsonPath.read(session, "$.user.id"));
		String token = JsonPath.read(session, "$.refreshToken");

		List<MvcResult> results = inParallel(5, () -> refresh(token, device).andReturn());
		assertThat(results).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isEqualTo(200));
		assertThat(liveTokens(userId)).isEqualTo(1);
		long usable = results.stream()
			.map(result -> (String) JsonPath.read(contentOf(result), "$.refreshToken"))
			.filter(issued -> db.fetchExists(REFRESH_TOKENS, REFRESH_TOKENS.TOKEN_HASH.eq(sha256(issued))
				.and(REFRESH_TOKENS.REVOKED_AT.isNull())))
			.count();
		assertThat(usable).isEqualTo(1);
	}

	@Test
	void anExpiredRefreshTokenIsRejected() throws Exception {
		String device = device();
		String token = JsonPath.read(signIn(Phone.random(), device), "$.refreshToken");
		db.update(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.EXPIRES_AT, Instant.now().minusSeconds(1))
			.where(REFRESH_TOKENS.TOKEN_HASH.eq(sha256(token)))
			.execute();
		refresh(token, device).andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void aDisabledAccountCannotSignInOrRefresh() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String session = signIn(phone, device);
		UUID userId = UUID.fromString(JsonPath.read(session, "$.user.id"));
		String token = JsonPath.read(session, "$.refreshToken");
		db.update(USERS).set(USERS.STATUS, "SUSPENDED").where(USERS.ID.eq(userId)).execute();

		refresh(token, device).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
		assertThat(liveTokens(userId)).isZero();

		resetResendCooldown(phone);
		String challengeId = challengeId(requestCode(phone.typed(), device, "am"));
		verify(challengeId, codeSentTo(phone), device, "am").andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"))
			.andExpect(jsonPath("$.accessToken").doesNotExist());
	}

	@Test
	void parallelGuessesCannotGetMoreThanFiveTries() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String challengeId = challengeId(requestCode(phone.typed(), device, "am"));
		String code = codeSentTo(phone);
		String wrong = code.equals("000000") ? "111111" : "000000";

		List<MvcResult> results = inParallel(12, () -> verify(challengeId, wrong, device, "am").andReturn());
		List<String> codes = results.stream().map(result -> (String) JsonPath.read(contentOf(result), "$.code")).toList();
		assertThat(codes).filteredOn("OTP_INVALID"::equals).hasSize(4);
		assertThat(codes).filteredOn("OTP_ATTEMPTS_EXCEEDED"::equals).hasSize(1);
		assertThat(codes).filteredOn("OTP_EXPIRED"::equals).hasSize(7);
		assertThat(db.fetchValue(OTP_CHALLENGES.ATTEMPTS, OTP_CHALLENGES.ID.eq(UUID.fromString(challengeId))))
			.isEqualTo((short) 5);
		verify(challengeId, code, device, "am").andExpect(jsonPath("$.code").value("OTP_EXPIRED"));
	}

	@Test
	void signInRecordsOnlyTheCurrentPolicyVersions() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String challengeId = challengeId(requestCode(phone.typed(), device, "am"));
		String code = codeSentTo(phone);
		mvc.perform(post("/v1/auth/otp/verify").contentType(MediaType.APPLICATION_JSON).content("""
				{"challengeId":"%s","code":"%s","deviceId":"%s","platform":"IOS",
				 "termsVersion":"2020-01","privacyVersion":"2020-01"}""".formatted(challengeId, code, device)))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[*].field").value(org.hamcrest.Matchers.contains("termsVersion",
					"privacyVersion")));
		// No attempt was used: the right versions still sign in with the same code.
		verify(challengeId, code, device, "am").andExpect(status().isOk());
	}

	@Test
	void consentGrantsForTermsAndPrivacyMustNameTheCurrentVersion() throws Exception {
		String auth = bearer(signIn(Phone.random(), device()));
		mvc.perform(post("/v1/me/consents").header(HttpHeaders.AUTHORIZATION, auth)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"grants":[{"type":"MARKETING","documentVersion":"any"},
					           {"type":"PRIVACY","documentVersion":"2020-01"}],"withdrawals":[]}"""))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors[0].field").value("grants[1].documentVersion"));
		mvc.perform(post("/v1/me/consents").header(HttpHeaders.AUTHORIZATION, auth)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"grants":[{"type":"TERMS","documentVersion":"2026-12-draft"}],"withdrawals":["MARKETING"]}"""))
			.andExpect(status().isNoContent());
	}

	@Test
	void whoAgreedToAnEarlierVersionIsToldOfTheNewOneUntilTheyAgree() throws Exception {
		Phone phone = Phone.random();
		String auth = bearer(signIn(phone, device()));
		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, auth))
			.andExpect(jsonPath("$.newPolicies.length()").value(0));

		db.execute("UPDATE identity.consents SET document_version = '2026-01' WHERE user_id = "
				+ "(SELECT id FROM identity.users WHERE phone_e164 = ?)", phone.e164());
		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, auth))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.newPolicies[*].document").value(org.hamcrest.Matchers.contains("TERMS", "PRIVACY")))
			.andExpect(jsonPath("$.newPolicies[0].version").value("2026-12-draft"));

		mvc.perform(post("/v1/me/consents").header(HttpHeaders.AUTHORIZATION, auth)
			.contentType(MediaType.APPLICATION_JSON)
			.content("""
					{"grants":[{"type":"TERMS","documentVersion":"2026-12-draft"}],"withdrawals":[]}"""))
			.andExpect(status().isNoContent());
		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, auth))
			.andExpect(jsonPath("$.newPolicies[*].document").value(org.hamcrest.Matchers.contains("PRIVACY")));
	}

	@Test
	void rateLimitKeysHoldNoPhoneNumberOrAddressInClear() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		signIn(phone, device);
		assertThat(redis.keys("rl:*")).isNotEmpty()
			.allSatisfy(key -> assertThat(key).doesNotContain(phone.national(), "127.0.0.1", device));
	}

	@Test
	void theGlobalSmsCeilingStopsNewCodes() throws Exception {
		redis.opsForValue().set("rl:sms:global", "100000", java.time.Duration.ofMinutes(10));
		requestCode(Phone.random().typed(), device(), "am").andExpect(status().isTooManyRequests())
			.andExpect(jsonPath("$.code").value("RATE_LIMITED"))
			.andExpect(header().exists(HttpHeaders.RETRY_AFTER));
	}

	@Test
	void aRefreshTokenPresentedFromAnotherDeviceEndsTheSession() throws Exception {
		String device = device();
		String session = signIn(Phone.random(), device);
		String token = JsonPath.read(session, "$.refreshToken");
		refresh(token, device()).andExpect(status().isUnauthorized());
		refresh(token, device).andExpect(status().isUnauthorized());
	}

	@Test
	void logoutEndsTheSession() throws Exception {
		String device = device();
		String token = JsonPath.read(signIn(Phone.random(), device), "$.refreshToken");
		mvc.perform(post("/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refreshToken\":\"" + token + "\"}")).andExpect(status().isNoContent());
		refresh(token, device).andExpect(status().isUnauthorized());
	}

	/** The push token goes with the session, but an old session says nothing about the current one. */
	@Test
	void signingOutEndsPushesToTheDevice() throws Exception {
		Phone phone = Phone.random();
		String device = device();
		String old = signIn(phone, device);
		resetResendCooldown(phone);
		String current = signIn(phone, device);
		mvc.perform(put("/v1/me/devices/" + device).header(HttpHeaders.AUTHORIZATION, bearer(current))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"platform\":\"IOS\",\"pushToken\":\"ExponentPushToken[" + UUID.randomUUID() + "]\"}"))
			.andExpect(status().isNoContent());
		logout(old);
		assertThat(devicesWithToken(device)).isEqualTo(1);
		logout(current);
		assertThat(devicesWithToken(device)).isZero();
	}

	/** Whether a push is enough depends on when the device was last seen (technical design §16). */
	@Test
	void refreshingShowsThatTheDeviceIsInUse() throws Exception {
		String device = device();
		String token = JsonPath.read(signIn(Phone.random(), device), "$.refreshToken");
		db.execute("UPDATE identity.user_devices SET last_seen_at = now() - interval '9 days' WHERE device_id = ?", device);
		refresh(token, device).andExpect(status().isOk());
		assertThat(db.fetch("SELECT 1 FROM identity.user_devices WHERE device_id = ? "
				+ "AND last_seen_at > now() - interval '1 minute'", device)).hasSize(1);
	}

	@Test
	void profileUpdatesUseOptimisticVersions() throws Exception {
		String session = signIn(Phone.random(), device());
		String auth = bearer(session);

		mvc.perform(patch("/v1/me").header(HttpHeaders.AUTHORIZATION, auth)
			.header(HttpHeaders.IF_MATCH, "\"0\"")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"  Hana \",\"calendarDisplay\":\"GREGORIAN\"}"))
			.andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
			.andExpect(jsonPath("$.firstName").value("Hana"))
			.andExpect(jsonPath("$.calendarDisplay").value("GREGORIAN"))
			.andExpect(jsonPath("$.timeDisplay").value("ETHIOPIAN"));

		mvc.perform(patch("/v1/me").header(HttpHeaders.AUTHORIZATION, auth)
			.header(HttpHeaders.IF_MATCH, "\"0\"")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"lastName\":\"Bekele\"}"))
			.andExpect(status().isPreconditionFailed())
			.andExpect(jsonPath("$.code").value("PRECONDITION_FAILED"));

		mvc.perform(patch("/v1/me").header(HttpHeaders.AUTHORIZATION, auth)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"<script>\"}"))
			.andExpect(status().isBadRequest());
	}

	@Test
	void namesAreCheckedAfterStrippingWithUnicodeRules() throws Exception {
		String auth = bearer(signIn(Phone.random(), device()));
		for (String bad : List.of("   ", "\u00a0\u2003\u200b", "a\tb", "ab\u202ecd", "x".repeat(61), "<b>")) {
			mvc.perform(patch("/v1/me").header(HttpHeaders.AUTHORIZATION, auth)
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"firstName\":" + json(bad) + "}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.errors[0].field").value("firstName"));
		}
		mvc.perform(patch("/v1/me").header(HttpHeaders.AUTHORIZATION, auth)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"\u00a0\u1200\u1293 \",\"lastName\":\"" + "\u1260".repeat(60) + "\"}"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.firstName").value("\u1200\u1293"));
	}

	@Test
	void ifMatchComparesStronglyAndAcceptsListsAndStar() throws Exception {
		String auth = bearer(signIn(Phone.random(), device()));
		patchName(auth, "W/\"0\"").andExpect(status().isPreconditionFailed());
		patchName(auth, "\"7\", \"0\"").andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, "\"1\""));
		patchName(auth, "*").andExpect(status().isOk()).andExpect(header().string(HttpHeaders.ETAG, "\"2\""));
		patchName(auth, "\"1\"").andExpect(status().isPreconditionFailed());
		patchName(auth, "2").andExpect(status().isPreconditionFailed());
		patchName(auth, "\"2\"").andExpect(status().isOk());
	}

	@Test
	void onlyTheDevInboxItselfIsPublic() throws Exception {
		mvc.perform(get("/dev/v1/sms-inbox").param("phone", "+251911234567")).andExpect(status().isOk());
		mvc.perform(get("/dev/v1/other")).andExpect(status().isUnauthorized());
	}

	@Test
	void staffTokensAreRejectedByTheUserApi() throws Exception {
		String staff = new StaffTokens(db, accessTokens).staffToken("PLATFORM_ADMIN");
		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, staff))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	@Test
	void userTokensAreRejectedByTheStaffApi() throws Exception {
		String session = signIn(Phone.random(), device());
		mvc.perform(get("/admin/v1/anything").header(HttpHeaders.AUTHORIZATION, bearer(session)))
			.andExpect(status().isUnauthorized());
	}

	@Test
	void aForgedTokenIsRejected() throws Exception {
		String session = signIn(Phone.random(), device());
		String token = JsonPath.read(session, "$.accessToken");
		String[] parts = token.split("\\.");
		String tampered = parts[0] + "." + parts[1] + "." + new StringBuilder(parts[2]).reverse();
		mvc.perform(get("/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
	}

	// --- helpers

	private ResultActions patchName(String auth, String ifMatch) throws Exception {
		return mvc.perform(patch("/v1/me").header(HttpHeaders.AUTHORIZATION, auth)
			.header(HttpHeaders.IF_MATCH, ifMatch)
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"firstName\":\"Hana\"}"));
	}

	/** Refresh tokens of the user that are neither rotated nor revoked. */
	private int liveTokens(UUID userId) {
		return db.fetchCount(REFRESH_TOKENS, REFRESH_TOKENS.USER_ID.eq(userId)
			.and(REFRESH_TOKENS.ROTATED_AT.isNull())
			.and(REFRESH_TOKENS.REVOKED_AT.isNull()));
	}

	private void rotatedSecondsAgo(String token, int seconds) {
		db.update(REFRESH_TOKENS)
			.set(REFRESH_TOKENS.ROTATED_AT, Instant.now().minusSeconds(seconds))
			.where(REFRESH_TOKENS.TOKEN_HASH.eq(sha256(token)))
			.execute();
	}

	/** Runs {@code task} {@code count} times at once and returns the results. */
	private static <T> List<T> inParallel(int count, Callable<T> task) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		try (ExecutorService pool = Executors.newFixedThreadPool(count)) {
			List<Future<T>> futures = new ArrayList<>();
			for (int i = 0; i < count; i++) {
				futures.add(pool.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get());
			}
			return results;
		}
	}

	private static String contentOf(MvcResult result) {
		try {
			return result.getResponse().getContentAsString();
		}
		catch (java.io.UnsupportedEncodingException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String refreshToken(ResultActions result) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.refreshToken");
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (java.security.NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static String json(String value) {
		StringBuilder out = new StringBuilder("\"");
		value.codePoints().forEach(cp -> {
			if (cp == '"' || cp == '\\') {
				out.append('\\').appendCodePoint(cp);
			}
			else if (cp < 0x20 || cp > 0x7e) {
				out.append(String.format("\\u%04x", cp));
			}
			else {
				out.appendCodePoint(cp);
			}
		});
		return out.append('"').toString();
	}

	private String signIn(Phone phone, String device) throws Exception {
		String challengeId = challengeId(requestCode(phone.typed(), device, "am"));
		return verify(challengeId, codeSentTo(phone), device, "am").andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
	}

	private ResultActions requestCode(String phone, String device, String language) throws Exception {
		return mvc.perform(post("/v1/auth/otp").contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.ACCEPT_LANGUAGE, language)
			.content("{\"phone\":\"" + phone + "\",\"deviceId\":\"" + device + "\"}"));
	}

	private ResultActions verify(String challengeId, String code, String device, String language) throws Exception {
		return mvc.perform(post("/v1/auth/otp/verify").contentType(MediaType.APPLICATION_JSON)
			.header(HttpHeaders.ACCEPT_LANGUAGE, language)
			.content("""
					{"challengeId":"%s","code":"%s","deviceId":"%s","platform":"IOS","appVersion":"0.1.0",
					 "termsVersion":"2026-12-draft","privacyVersion":"2026-12-draft"}""".formatted(challengeId, code,
					device)));
	}

	private ResultActions refresh(String refreshToken, String device) throws Exception {
		return mvc.perform(post("/v1/auth/token/refresh").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refreshToken\":\"" + refreshToken + "\",\"deviceId\":\"" + device + "\"}"));
	}

	private void logout(String sessionJson) throws Exception {
		mvc.perform(post("/v1/auth/logout").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refreshToken\":\"" + JsonPath.read(sessionJson, "$.refreshToken") + "\"}"))
			.andExpect(status().isNoContent());
	}

	private int devicesWithToken(String device) {
		return db.fetch("SELECT 1 FROM identity.user_devices WHERE device_id = ? AND push_token IS NOT NULL", device)
			.size();
	}

	private String codeSentTo(Phone phone) throws Exception {
		String inbox = mvc.perform(get("/dev/v1/sms-inbox").param("phone", phone.e164()))
			.andExpect(status().isOk())
			.andReturn().getResponse().getContentAsString();
		List<String> codes = JsonPath.read(inbox, "$[*].code");
		assertThat(codes).isNotEmpty();
		return codes.getFirst();
	}

	/** The resend cooldown is a Redis counter keyed by a hash of the phone; clearing all cooldowns is simplest. */
	private void resetResendCooldown(Phone phone) {
		redis.delete(redis.keys("rl:otp:resend:*"));
	}

	private static String challengeId(ResultActions result) throws Exception {
		return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.challengeId");
	}

	private static String bearer(String sessionJson) {
		return "Bearer " + JsonPath.<String>read(sessionJson, "$.accessToken");
	}

	private static String device() {
		return "test-" + UUID.randomUUID();
	}

	/** A random Ethio Telecom number, typed the way people type it. */
	record Phone(String national) {

		static Phone random() {
			return new Phone("9" + TestNumbers.next());
		}

		String typed() {
			return "0" + national.substring(0, 3) + " " + national.substring(3, 6) + " " + national.substring(6);
		}

		String e164() {
			return "+251" + national;
		}

	}

}
