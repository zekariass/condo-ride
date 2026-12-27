package com.condoride.api.identity.application;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Pattern;

import com.condoride.api.IntegrationTest;
import com.condoride.api.Traces;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.settlement.application.WalletViews.TransactionType;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Closing an account, changing one's mind, and what is left after the erasure (technical design §20.3). */
@IntegrationTest
class AccountClosureTests {

	private static final String DELETION = "/v1/me/deletion-request";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	AccountClosures closures;

	private final String phone = "9" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);

	private final String device = "test-" + UUID.randomUUID();

	@Test
	void theAccountIsClosedAtOnceAndEverybodyIsSignedOut() throws Exception {
		String session = signIn(device);
		String tablet = signIn("test-" + UUID.randomUUID());
		send(session, put("/v1/me/devices/" + device), "{\"platform\":\"IOS\",\"pushToken\":\"push-" + device + "\"}")
			.andExpect(status().isNoContent());
		send(session, get(DELETION), null).andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(jsonPath("$.open").isEmpty())
			.andExpect(jsonPath("$.creditLost.amountMinor").value(0))
			.andExpect(jsonPath("$.daysToChangeMind").value(14));

		String answer = body(send(session, post(DELETION), null).andExpect(status().isOk()));
		Instant eraseAfter = Instant.parse(JsonPath.<String>read(answer, "$.eraseAfter"));
		assertThat(Duration.between(Instant.now(), eraseAfter)).isBetween(Duration.ofDays(14).minusMinutes(1),
				Duration.ofDays(14));
		// The answer was lost: asked again, nothing changes and no second SMS goes out.
		assertThat(body(send(session, post(DELETION), null).andExpect(status().isOk()))).isEqualTo(answer);

		assertThat(stored(session)).isEqualTo("CLOSED");
		refresh(session, device).andExpect(status().isUnauthorized());
		refresh(tablet, device).andExpect(status().isUnauthorized());
		assertThat(Traces.of(db, "push-" + device)).isEmpty();
		assertThat(texts()).filteredOn(text -> text.contains("will be deleted in 14 days")).hasSize(1);

		// The access token lives a few minutes longer, but gives nothing away any more.
		send(session, post("/v1/me/data-export"), null).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
		closures.eraseDue();
		assertThat(stored(session)).isEqualTo("CLOSED");
	}

	@Test
	void signingInBringsItBackAsItWas() throws Exception {
		String session = signIn(device);
		db.execute("UPDATE identity.users SET status = 'RESTRICTED' WHERE id = ?", id(session));
		send(session, post(DELETION), null).andExpect(status().isOk());

		String back = signIn(device);
		assertThat(JsonPath.<Boolean>read(back, "$.restored")).isTrue();
		assertThat(JsonPath.<Boolean>read(back, "$.newUser")).isFalse();
		assertThat(JsonPath.<String>read(back, "$.user.status")).isEqualTo("RESTRICTED");
		assertThat(id(back)).isEqualTo(id(session));
		assertThat(JsonPath.<Boolean>read(signIn(device), "$.restored")).isFalse();

		Traces.due(db, id(session));
		closures.eraseDue();
		assertThat(stored(session)).isEqualTo("RESTRICTED");
		// And again, from the start.
		send(back, post(DELETION), null).andExpect(status().isOk());
		assertThat(stored(session)).isEqualTo("CLOSED");
	}

	@Test
	void nobodyGetsOutOfASuspensionLikeThis() throws Exception {
		String session = signIn(device);
		db.execute("UPDATE identity.users SET status = 'SUSPENDED' WHERE id = ?", id(session));
		send(session, post(DELETION), null).andExpect(status().isForbidden())
			.andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
		// Closed by staff, not by the person: signing in does not open it.
		db.execute("UPDATE identity.users SET status = 'CLOSED' WHERE id = ?", id(session));
		send(session, post(DELETION), null).andExpect(status().isForbidden());
		verify(device).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
	}

	@Test
	void afterTheErasureNothingSaysWhoItWasAndTheNumberIsFree() throws Exception {
		String session = signIn(device);
		UUID id = id(session);
		String name = "Erased" + phone;
		send(session, patch("/v1/me"), "{\"firstName\":\"%s\"}".formatted(name)).andExpect(status().isOk());
		send(session, post(DELETION), null).andExpect(status().isOk());
		assertThat(Traces.of(db, name, phone)).containsExactlyInAnyOrder("identity.users: " + name,
				"identity.users: " + phone, "identity.otp_challenges: " + phone);

		Traces.due(db, id);
		closures.eraseDue();
		assertThat(stored(session)).isEqualTo("PSEUDONYMISED");
		assertThat(Traces.of(db, name, phone, device)).isEmpty();
		assertThat(db.fetchValue("SELECT erased_at IS NOT NULL FROM identity.account_closures WHERE user_id = ?", id))
			.isEqualTo(true);
		closures.eraseDue();

		String anew = signIn(device);
		assertThat(JsonPath.<Boolean>read(anew, "$.newUser")).isTrue();
		assertThat(JsonPath.<Boolean>read(anew, "$.restored")).isFalse();
		assertThat(id(anew)).isNotEqualTo(id);
	}

	/** Either the account is back, or there is a new one: never a session of an account that is gone. */
	@Test
	void signingInAtTheMomentOfTheErasure() throws Exception {
		String session = signIn(device);
		send(session, post(DELETION), null).andExpect(status().isOk());
		Traces.due(db, id(session));
		String challenge = requested(device);
		String code = code();
		CountDownLatch start = new CountDownLatch(1);
		try (var threads = Executors.newFixedThreadPool(2)) {
			var signingIn = threads.submit(() -> {
				start.await();
				return body(verify(challenge, code, device).andExpect(status().isOk()));
			});
			var erasing = threads.submit(() -> {
				start.await();
				closures.eraseDue();
				return null;
			});
			start.countDown();
			erasing.get();
			String after = signingIn.get();
			boolean restored = JsonPath.<Boolean>read(after, "$.restored");
			assertThat(JsonPath.<Boolean>read(after, "$.newUser")).isEqualTo(!restored);
			assertThat(id(after).equals(id(session))).isEqualTo(restored);
			assertThat(stored(after)).isEqualTo("ACTIVE");
			assertThat(stored(session)).isEqualTo(restored ? "ACTIVE" : "PSEUDONYMISED");
		}
	}

	@Test
	void theCopyIsAPageInTheLanguageOfTheAccount() throws Exception {
		String session = signIn(device);
		send(session, post("/v1/me/data-export"), null).andExpect(status().isOk())
			.andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/html;charset=UTF-8"))
			.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
			.andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, containsString("attachment; filename=\"condo-ride-")))
			.andExpect(content().string(containsString("+251" + phone)))
			.andExpect(content().string(containsString("Terms")));
		send(session, patch("/v1/me"), "{\"language\":\"am\"}").andExpect(status().isOk());
		assertThat(body(send(session, post("/v1/me/data-export"), null))).contains("lang=\"am\"", "የአገልግሎት ውል");
	}

	/** A new status needs words for the copy. */
	@Test
	void everyCodeOnTheCopyHasWords() throws Exception {
		Properties words = PropertiesLoaderUtils.loadProperties(new ClassPathResource("messages.properties"));
		for (String column : List.of("booking.bookings.payment_method", "booking.bookings.status",
				"booking.recurring_seat_bookings.status", "ride.rides.status", "ride.recurring_schedules.status",
				"reward.credits.source", "reward.credits.status", "reward.driver_awards.status",
				"driver.driver_profiles.verification_status",
				"driver.verification_documents.status", "fleet.vehicles.status",
				"fleet.driver_vehicle_authorisations.relation", "identity.consents.consent_type",
				"identity.user_devices.platform", "safety.ratings.tags", "safety.support_cases.topic")) {
			String[] name = column.split("\\.");
			String checks = db.fetchValue("SELECT string_agg(pg_get_constraintdef(c.oid), ' ') FROM pg_constraint c "
					+ "JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = c.conkey[1] WHERE c.contype = 'c' "
					+ "AND c.conrelid = ?::regclass AND a.attname = ? AND cardinality(c.conkey) = 1", name[0] + "." + name[1],
					name[2]).toString();
			var codes = Pattern.compile("'([A-Z_]+)'").matcher(checks).results().map(found -> found.group(1)).toList();
			assertThat(codes).as(column).isNotEmpty();
			assertThat(codes).as(column).allMatch(code -> words.containsKey("copy.word." + code));
		}
		for (TransactionType type : TransactionType.values()) {
			assertThat(words).containsKey("copy.word." + type);
		}
		for (DocumentType type : DocumentType.values()) {
			assertThat(words).containsKey("copy.word." + type);
		}
	}

	// ------------------------------------------------------------------------------------------------ helpers

	private ResultActions send(String session, MockHttpServletRequestBuilder request, String json) throws Exception {
		request.header(HttpHeaders.AUTHORIZATION, "Bearer " + JsonPath.<String>read(session, "$.accessToken"));
		if (json != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(json);
		}
		return mvc.perform(request);
	}

	private ResultActions refresh(String session, String device) throws Exception {
		return mvc.perform(post("/v1/auth/token/refresh").contentType(MediaType.APPLICATION_JSON)
			.content("{\"refreshToken\":\"%s\",\"deviceId\":\"%s\"}".formatted(JsonPath.<String>read(session, "$.refreshToken"),
					device)));
	}

	private String signIn(String device) throws Exception {
		return body(verify(device).andExpect(status().isOk()));
	}

	private ResultActions verify(String device) throws Exception {
		return verify(requested(device), code(), device);
	}

	private String requested(String device) throws Exception {
		redis.delete(redis.keys("rl:otp:resend:*"));
		return JsonPath.read(body(mvc.perform(post("/v1/auth/otp").header(HttpHeaders.ACCEPT_LANGUAGE, "en")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"phone\":\"0%s\",\"deviceId\":\"%s\"}".formatted(phone, device))).andExpect(status().isAccepted())),
				"$.challengeId");
	}

	private ResultActions verify(String challenge, String code, String device) throws Exception {
		String config = body(mvc.perform(get("/v1/app-config")));
		return mvc.perform(post("/v1/auth/otp/verify").contentType(MediaType.APPLICATION_JSON).content("""
				{"challengeId":"%s","code":"%s","deviceId":"%s","platform":"IOS","language":"en","termsVersion":"%s",\
				"privacyVersion":"%s"}""".formatted(challenge, code, device,
				JsonPath.<String>read(config, "$.policies.termsVersion"),
				JsonPath.<String>read(config, "$.policies.privacyVersion"))));
	}

	/** Of the newest message with a code. */
	private String code() throws Exception {
		return texts().stream()
			.map(text -> Pattern.compile("code: (\\d{6})").matcher(text))
			.filter(java.util.regex.Matcher::find)
			.map(found -> found.group(1))
			.findFirst()
			.orElseThrow();
	}

	private List<String> texts() throws Exception {
		return JsonPath.read(body(mvc.perform(get("/dev/v1/sms-inbox").param("phone", "+251" + phone))), "$[*].text");
	}

	private String stored(String session) {
		return db.fetchValue("SELECT status FROM identity.users WHERE id = ?", id(session)).toString();
	}

	private static UUID id(String session) {
		return UUID.fromString(JsonPath.read(session, "$.user.id"));
	}

	private static String body(ResultActions result) throws Exception {
		return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

}
