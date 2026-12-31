package com.condoride.api.admin;

import com.condoride.api.IntegrationTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** {@code GET /v1/app-config} (API specification §2.1): public, cacheable, only client-visible flags. */
@IntegrationTest
class AppConfigTests {

	@Autowired
	MockMvc mvc;

	@Test
	void returnsVersionsLanguagesFlagsAndEmergencyNumbersWithoutSignIn() throws Exception {
		mvc.perform(get("/v1/app-config"))
			.andExpect(status().isOk())
			.andExpect(header().string("Cache-Control", "max-age=300, public"))
			.andExpect(jsonPath("$.minSupportedVersion").value("0.1.0"))
			.andExpect(jsonPath("$.languages[0]").value("am"))
			.andExpect(jsonPath("$.languages[1]").value("en"))
			.andExpect(jsonPath("$.defaultLanguage").value("am"))
			.andExpect(jsonPath("$.features.doorstep_pickup").doesNotExist())
			.andExpect(jsonPath("$.features.digital_payments").value(false))
			.andExpect(jsonPath("$.emergencyNumbers[0].key").value("police"))
			.andExpect(jsonPath("$.policies.termsVersion").exists())
			.andExpect(jsonPath("$.appStoreUrl").doesNotExist())
			.andExpect(jsonPath("$.websiteUrl").value("http://localhost:3101"));
	}

	@Test
	void serverOnlyFlagsAreNotExposed() throws Exception {
		mvc.perform(get("/v1/app-config"))
			.andExpect(jsonPath("$.features.passenger_credit").doesNotExist())
			.andExpect(jsonPath("$.features.arifpay").doesNotExist());
	}

}
