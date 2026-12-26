package com.condoride.api.passenger;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import com.condoride.api.platform.security.AccessTokens;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class TrustedContactTests {

	private static final String PATH = "/v1/me/trusted-contacts";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	private UUID userId;

	private String own;

	@BeforeEach
	void setUp() {
		userId = UUID.randomUUID();
		own = "+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);
		db.execute("INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)", userId, own);
	}

	@Test
	void threeAtMostInTheOrderTheyWereAdded() throws Exception {
		add("Mother", "0911 000 001").andExpect(status().isCreated()).andExpect(jsonPath("$.phone").value("+251911000001"));
		add("Brother", "+251 711 000 002").andExpect(status().isCreated());
		add("Friend", "911000003").andExpect(status().isCreated());
		add("Neighbour", "0911000004").andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		// The same number is the same person.
		add(" Mum ", "+251911000001").andExpect(status().isCreated());
		assertThat(names()).containsExactly("Mum", "Brother", "Friend");
	}

	@Test
	void refusesOwnAndForeignNumbersAndMissingNames() throws Exception {
		add("Me", own).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("phone"));
		add("Abroad", "+441632960001").andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("phone"));
		add(" ", "0911000001").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("name"));
		assertThat(names()).isEmpty();
	}

	@Test
	void consentLastsAsLongAsThereIsAContact() throws Exception {
		assertThat(consents()).isZero();
		String first = JsonPath.read(add("Mother", "0911000001").andReturn().getResponse().getContentAsString(), "$.id");
		String second = JsonPath.read(add("Father", "0911000002").andReturn().getResponse().getContentAsString(), "$.id");
		assertThat(consents()).isEqualTo(1);
		send(delete(PATH + "/" + first)).andExpect(status().isNoContent());
		assertThat(consents()).isEqualTo(1);

		UUID other = UUID.randomUUID();
		db.execute("INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)", other,
				"+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999));
		mvc.perform(delete(PATH + "/" + second).header(HttpHeaders.AUTHORIZATION,
				"Bearer " + tokens.issueForUser(other, List.of("PASSENGER")).value()));
		assertThat(names()).containsExactly("Father");

		send(delete(PATH + "/" + second)).andExpect(status().isNoContent());
		send(delete(PATH + "/" + second)).andExpect(status().isNoContent());
		assertThat(names()).isEmpty();
		assertThat(consents()).isZero();
	}

	private int consents() {
		return db.resultQuery("SELECT count(*)::int FROM identity.consents WHERE user_id = ? "
				+ "AND consent_type = 'TRUSTED_CONTACT_SHARING' AND withdrawn_at IS NULL", userId)
			.fetchOne(0, Integer.class);
	}

	private List<String> names() throws Exception {
		return JsonPath.read(send(get(PATH)).andReturn().getResponse().getContentAsString(), "$[*].name");
	}

	private ResultActions add(String name, String phone) throws Exception {
		return send(post(PATH).contentType(MediaType.APPLICATION_JSON)
			.content("{\"name\":\"%s\",\"phone\":\"%s\"}".formatted(name, phone)));
	}

	private ResultActions send(MockHttpServletRequestBuilder request) throws Exception {
		return mvc.perform(request.header(HttpHeaders.AUTHORIZATION,
				"Bearer " + tokens.issueForUser(userId, List.of("PASSENGER")).value()));
	}

}
