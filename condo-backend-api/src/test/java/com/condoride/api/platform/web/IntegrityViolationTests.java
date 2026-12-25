package com.condoride.api.platform.web;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.condoride.api.IntegrationTest;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A violated database constraint is a 4xx, and neither the response nor the log repeats PostgreSQL's text, which can
 * quote the failing row (technical design §24: no full phone numbers in logs).
 */
@IntegrationTest
@ExtendWith(OutputCaptureExtension.class)
class IntegrityViolationTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Test
	void aCheckViolationIsValidationFailedAndLogsNoRowData(CapturedOutput output) throws Exception {
		String phone = "+25191" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999) + "99";
		mvc.perform(post("/v1/test/integrity/check").with(user("passenger-1"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"phone\":\"" + phone + "\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(content().string(not(containsString(phone))));
		assertThat(output).contains("SQLState 23514", "users_phone_e164_check").doesNotContain(phone);
	}

	@Test
	void aUniqueViolationIsInvalidStateAndLogsNoRowData(CapturedOutput output) throws Exception {
		String phone = "+2519" + ThreadLocalRandom.current().nextInt(10_000_000, 99_999_999);
		mvc.perform(post("/v1/test/integrity/unique").with(user("passenger-1"))
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"phone\":\"" + phone + "\"}"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"))
			.andExpect(content().string(not(containsString(phone))));
		assertThat(output).contains("SQLState 23505", "users_phone_e164_key").doesNotContain(phone);
	}

	@Test
	void driverMessagesLeaveOutTheFailingRow() {
		String phone = "+25191" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999) + "99";
		DataIntegrityViolationException ex = catchThrowableOfType(DataIntegrityViolationException.class,
				() -> db.execute("INSERT INTO identity.users (id, phone_e164) VALUES (?, ?)", UUID.randomUUID(),
						phone));
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			assertThat(cause.getMessage()).doesNotContain(phone).doesNotContain("Failing row");
		}
	}

}
