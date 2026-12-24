package com.condoride.api.platform.web;

import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.platform.web.idempotency.Idempotent;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Idempotency-Key contract (API specification §1.4). */
@IntegrationTest
class IdempotencyTests {

	static final String BODY = "{\"item\":\"seat\",\"seats\":2}";

	@Autowired
	MockMvc mvc;

	@Test
	void repeatingARequestReplaysTheStoredResponseWithoutRunningTheHandlerAgain() throws Exception {
		String key = UUID.randomUUID().toString();
		int before = TestEndpoints.ORDERS_CREATED.get();

		String first = mvc.perform(order(key, "rider-a", BODY))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.total.amountMinor").value(12_000))
			.andExpect(header().doesNotExist(Idempotent.REPLAYED_HEADER))
			.andReturn().getResponse().getContentAsString();

		String second = mvc.perform(order(key, "rider-a", BODY))
			.andExpect(status().isCreated())
			.andExpect(header().string(Idempotent.REPLAYED_HEADER, "true"))
			.andReturn().getResponse().getContentAsString();

		assertThat(second).isEqualTo(first);
		assertThat(TestEndpoints.ORDERS_CREATED.get()).isEqualTo(before + 1);
	}

	@Test
	void reusingAKeyWithADifferentBodyIsRejected() throws Exception {
		String key = UUID.randomUUID().toString();
		mvc.perform(order(key, "rider-b", BODY)).andExpect(status().isCreated());
		mvc.perform(order(key, "rider-b", "{\"item\":\"seat\",\"seats\":3}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
	}

	@Test
	void keysAreScopedPerCaller() throws Exception {
		String key = UUID.randomUUID().toString();
		int before = TestEndpoints.ORDERS_CREATED.get();
		mvc.perform(order(key, "rider-c", BODY)).andExpect(status().isCreated());
		mvc.perform(order(key, "rider-d", BODY))
			.andExpect(status().isCreated())
			.andExpect(header().doesNotExist(Idempotent.REPLAYED_HEADER));
		assertThat(TestEndpoints.ORDERS_CREATED.get()).isEqualTo(before + 2);
	}

	@Test
	void theKeyIsRequired() throws Exception {
		mvc.perform(post("/v1/test/orders").with(user("rider-e")).contentType(MediaType.APPLICATION_JSON).content(BODY))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
	}

	@Test
	void businessErrorsAreReplayedToo() throws Exception {
		String key = UUID.randomUUID().toString();
		MockHttpServletRequestBuilder cancel = post("/v1/test/orders/42/cancel").with(user("rider-f"))
			.header(Idempotent.HEADER, key);
		mvc.perform(cancel).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
		mvc.perform(post("/v1/test/orders/42/cancel").with(user("rider-f")).header(Idempotent.HEADER, key))
			.andExpect(status().isConflict())
			.andExpect(header().string(Idempotent.REPLAYED_HEADER, "true"))
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
	}

	private static MockHttpServletRequestBuilder order(String key, String caller, String body) {
		return post("/v1/test/orders").with(user(caller))
			.header(Idempotent.HEADER, key)
			.contentType(MediaType.APPLICATION_JSON)
			.content(body);
	}

}
