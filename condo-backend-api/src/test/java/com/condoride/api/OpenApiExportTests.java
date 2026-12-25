package com.condoride.api;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Writes the OpenAPI 3.1 contract to {@code ../api/openapi.json}. Commit the file with the change that alters it;
 * CI regenerates it and fails when the committed copy differs (technical design §26: OpenAPI diff check).
 */
@IntegrationTest
class OpenApiExportTests {

	static final Path OUTPUT = Path.of("..", "api", "openapi.json");

	@Autowired
	MockMvc mvc;

	@Test
	void exportsTheContract() throws Exception {
		String spec = mvc.perform(get("/v3/api-docs/all"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		assertThat(spec).contains("\"openapi\" : \"3.1").contains("/v1/app-config").doesNotContain("/v1/test/");
		// Clients must see that publishing needs a key.
		assertThat(JsonPath.<List<String>>read(spec,
				"$.paths['/v1/driver/rides'].post.parameters[?(@.name == 'Idempotency-Key' && @.required == true)].in"))
			.containsExactly("header");

		Files.createDirectories(OUTPUT.getParent());
		Files.writeString(OUTPUT, spec.strip() + "\n", StandardCharsets.UTF_8);
	}

}
