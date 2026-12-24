package com.condoride.api;

import org.testcontainers.containers.GenericContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;

/** Real PostgreSQL + PostGIS and Redis for integration tests (technical design §25), same images as docker-compose. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	static final DockerImageName POSTGIS = DockerImageName.parse("imresamu/postgis:18-3.6.1-bookworm")
		.asCompatibleSubstituteFor("postgres");

	static final DockerImageName REDIS = DockerImageName.parse("redis:8.12.2-alpine");

	@Bean
	@ServiceConnection
	PostgreSQLContainer postgres() {
		return new PostgreSQLContainer(POSTGIS);
	}

	@Bean
	@ServiceConnection(name = "redis")
	GenericContainer<?> redis() {
		return new GenericContainer<>(REDIS).withExposedPorts(6379);
	}

}
