package com.condoride.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.modulith.Modulithic;

/**
 * Condo Ride modular monolith. Each direct sub-package is an application module with its own
 * PostgreSQL schema (technical design §6). {@code platform} is the shared kernel.
 */
@Modulithic(systemName = "Condo Ride", sharedModules = "platform")
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class CondoBackendApiApplication {

	public static void main(String[] args) {
		SpringApplication.run(CondoBackendApiApplication.class, args);
	}

}
