package com.condoride.api;

import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;

/**
 * Migrates the database and ends: the step before a rollout (technical design §26, infra/deploy/deploy.sh). It reads the
 * same settings as the API but starts nothing of it. Not a {@code @Configuration}, so that the API does not pick it up.
 *
 * <pre>java -cp app.jar com.condoride.api.MigrateDatabase</pre>
 */
@ImportAutoConfiguration({ DataSourceAutoConfiguration.class, FlywayAutoConfiguration.class })
public class MigrateDatabase {

	public static void main(String[] args) {
		new SpringApplicationBuilder(MigrateDatabase.class).web(WebApplicationType.NONE)
			.run("--spring.flyway.enabled=true")
			.close();
	}

}
