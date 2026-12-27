package com.condoride.api;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import com.condoride.api.platform.security.AccessTokens;
import org.jooq.DSLContext;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every endpoint with a rate limit (technical design §20.4) counts, refuses with the time left once a counter is full,
 * and counts each person on their own. The request shows which counters it uses; each of them is filled in turn.
 */
@IntegrationTest
class RateLimitTests {

	private static final String PHONE = "0911234599";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	StringRedisTemplate redis;

	/** Endpoint, who asks, and how many counters it has. */
	@ParameterizedTest(name = "{0}")
	@CsvSource({ "POST /v1/fare-quotes, user, 1", "POST /v1/recurring-seat-bookings/preview, user, 1",
			"POST /v1/rides/search, user, 1", "POST /v1/rides/smart-search, user, 1", "GET /v1/rides/{id}/live, user, 1",
			"POST /v1/driver/locations, user, 1", "POST /v1/support-cases, user, 1",
			"POST /v1/support-cases/{id}/messages, user, 1", "PUT /v1/sos/{id}/location, user, 1",
			"POST /v1/referrals, user, 1", "POST /v1/me/data-export, user, 1", "GET /public/v1/routes, nobody, 1",
			"GET /public/v1/trip-shares/{token}, nobody, 1",
			// The cooldown, the phone, the device, the address, and all sign-in messages together.
			"POST /v1/auth/otp, nobody, 5", "POST /v1/auth/otp/verify, nobody, 1", "POST /v1/auth/token/refresh, nobody, 1",
			// The e-mail address and the address of the connection.
			"POST /admin/v1/auth/login, nobody, 2", "POST /admin/v1/auth/mfa/verify, nobody, 1",
			"POST /admin/v1/auth/mfa/enrol, nobody, 1", "POST /admin/v1/auth/mfa/enrol/confirm, nobody, 1",
			"POST /admin/v1/me/password, staff, 1", "POST /admin/v1/finance/evidence, staff, 1" })
	void aFullCounterRefuses(String endpoint, String who, int counters) throws Exception {
		SampleRequests samples = new SampleRequests(mvc);
		String one = bearer(who);
		send(samples, endpoint, one);
		Set<String> used = counters();
		assertThat(used).hasSize(counters);
		assertThat(used).as("no personal data").noneMatch(key -> key.contains(PHONE.substring(1)) || key.contains("127.0.0.1")
				|| key.contains("@"));

		assertThat(used).as("end on their own").allMatch(counter -> redis.getExpire(counter) > 0);

		for (String counter : used) {
			redis.delete(counters());
			redis.opsForValue().set(counter, "1000000", Duration.ofSeconds(50));
			var refused = send(samples, endpoint, one);
			assertThat(refused.getStatus()).as(counter).isEqualTo(429);
			assertThat(refused.getContentAsString()).contains("RATE_LIMITED");
			assertThat(Integer.parseInt(refused.getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1, 50);
			if (one != null) {
				assertThat(send(samples, endpoint, bearer(who)).getStatus()).as("somebody else").isNotEqualTo(429);
			}
		}
	}

	private MockHttpServletResponse send(SampleRequests samples, String endpoint,
			String bearer) throws Exception {
		String[] parts = endpoint.split(" ");
		MockHttpServletRequestBuilder request = samples.to(parts[0], parts[1], Map.of("token", "s".repeat(43)));
		if (bearer != null) {
			request.header(HttpHeaders.AUTHORIZATION, bearer);
		}
		if (parts[1].equals("/v1/auth/otp")) {
			request.contentType(MediaType.APPLICATION_JSON)
				.content("{\"phone\":\"" + PHONE + "\",\"deviceId\":\"sample-device\"}");
		}
		return mvc.perform(request).andReturn().getResponse();
	}

	private String bearer(String who) {
		return switch (who) {
			case "user" -> "Bearer " + tokens.issueForUser(UUID.randomUUID(), List.of("PASSENGER", "DRIVER")).value();
			case "staff" -> new StaffTokens(db, tokens).staffToken("FINANCE_OFFICER");
			default -> null;
		};
	}

	private Set<String> counters() {
		return new TreeSet<>(redis.keys("rl:*"));
	}

}
