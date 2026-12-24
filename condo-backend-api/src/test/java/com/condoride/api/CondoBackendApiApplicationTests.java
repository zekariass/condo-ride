package com.condoride.api;

import java.util.List;

import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.SchedulerException;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@IntegrationTest
class CondoBackendApiApplicationTests {

	@Autowired
	DSLContext db;

	@Autowired
	Scheduler scheduler;

	@Autowired
	MockMvc mvc;

	@Test
	void migrationsCreateAllModuleSchemasAndExtensions() {
		List<String> schemas = db.select(field(name("schema_name"), String.class))
			.from(table(name("information_schema", "schemata")))
			.fetch(0, String.class);
		assertThat(schemas).contains("platform", "quartz", "identity", "passenger", "driver", "fleet", "geo", "ride",
				"booking", "demand", "pricing", "payment", "ledger", "settlement", "reward", "notification", "safety",
				"admin", "reporting");
		assertThat(schemas).doesNotContain("credit");

		List<String> extensions = db.select(field(name("extname"), String.class))
			.from(table(name("pg_extension")))
			.fetch(0, String.class);
		assertThat(extensions).contains("postgis", "pg_trgm", "pgcrypto", "citext");
	}

	@Test
	void platformJobsAreStoredInTheClusteredQuartzSchema() throws SchedulerException {
		assertThat(scheduler.getMetaData().isJobStoreClustered()).isTrue();
		assertThat(scheduler.checkExists(JobKey.jobKey("outbox-resubmission", "platform"))).isTrue();
		assertThat(scheduler.checkExists(JobKey.jobKey("idempotency-purge", "platform"))).isTrue();
	}

	@Test
	void healthIsPublic() throws Exception {
		mvc.perform(get("/actuator/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
	}

}
