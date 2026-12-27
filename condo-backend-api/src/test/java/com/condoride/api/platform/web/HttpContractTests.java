package com.condoride.api.platform.web;

import com.condoride.api.IntegrationTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** RFC 9457 problems with stable codes and correlation IDs (API specification §1.5, §4). */
@IntegrationTest
class HttpContractTests {

	@Autowired
	MockMvc mvc;

	@Test
	void unauthenticatedCallsGetAProblemWithCodeAndCorrelationId() throws Exception {
		mvc.perform(get("/v1/me").header(CorrelationId.HEADER, "test-correlation-0001"))
			.andExpect(status().isUnauthorized())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(header().string(CorrelationId.HEADER, "test-correlation-0001"))
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
			.andExpect(jsonPath("$.type").value("https://api.condoride.et/problems/unauthenticated"))
			.andExpect(jsonPath("$.correlationId").value("test-correlation-0001"));
	}

	@Test
	void invalidCorrelationIdsAreReplaced() throws Exception {
		mvc.perform(get("/v1/app-config").header(CorrelationId.HEADER, "<script>"))
			.andExpect(status().isOk())
			.andExpect(header().string(CorrelationId.HEADER, not(containsString("<"))));
	}

	@Test
	void unknownPathsAreNotFoundProblems() throws Exception {
		mvc.perform(get("/v1/does-not-exist").with(user("passenger-1")))
			.andExpect(status().isNotFound())
			.andExpect(jsonPath("$.code").value("NOT_FOUND"));
	}

	@Test
	void validationErrorsListTheFields() throws Exception {
		mvc.perform(post("/v1/test/orders").with(user("passenger-1"))
			.header("Idempotency-Key", "validation-key-000000001")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{\"item\":\"\",\"seats\":0}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
			.andExpect(jsonPath("$.errors.length()").value(2));
	}

	@Test
	void malformedJsonIsAProblemWithoutParserDetails() throws Exception {
		mvc.perform(post("/v1/test/orders").with(user("passenger-1"))
			.header("Idempotency-Key", "malformed-key-0000000001")
			.contentType(MediaType.APPLICATION_JSON)
			.content("{not json"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"))
			.andExpect(jsonPath("$.detail").value("The request could not be read."));
	}

	@Test
	void unexpectedErrorsRevealNothing() throws Exception {
		mvc.perform(post("/v1/test/boom").with(user("passenger-1")))
			.andExpect(status().isInternalServerError())
			.andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
			.andExpect(content().string(not(containsString("internal detail"))));
	}

	@Test
	void whenNoDatabaseConnectionIsFreeTheAnswerSaysToComeBack() throws Exception {
		mvc.perform(post("/v1/test/overload").with(user("passenger-1")))
			.andExpect(status().isServiceUnavailable())
			.andExpect(header().string("Retry-After", "5"))
			.andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
	}

	@Test
	void apiResponsesForbidActiveContentButApiDocsStayUsable() throws Exception {
		mvc.perform(get("/v1/app-config"))
			.andExpect(header().string("Content-Security-Policy", containsString("default-src 'none'")));
		mvc.perform(get("/v3/api-docs/all"))
			.andExpect(status().isOk())
			.andExpect(header().doesNotExist("Content-Security-Policy"));
	}

	@Test
	void amharicIsAnAcceptedLanguage() throws Exception {
		// Amharic texts are not reviewed yet, so Amharic requests fall back to English while keeping the code.
		mvc.perform(get("/v1/me").header("Accept-Language", "am"))
			.andExpect(status().isUnauthorized())
			.andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
			.andExpect(jsonPath("$.title").value("Sign-in required"));
	}

}
