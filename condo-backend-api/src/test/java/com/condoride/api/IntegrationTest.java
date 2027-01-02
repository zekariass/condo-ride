package com.condoride.api;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.core.annotation.AliasFor;
import org.springframework.test.context.ActiveProfiles;

/**
 * Full application context on Testcontainers PostGIS + Redis, with MockMvc. Every integration test uses exactly
 * this annotation so they all share one cached context (and one pair of containers). The {@code test} profile is
 * active (development-only beans such as the dev SMS inbox require {@code local} or {@code test}), and rate-limit
 * counters are cleared before each test ({@link RateLimitIsolation}).
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest(properties = { "springdoc.api-docs.enabled=true", "spring.quartz.auto-startup=false",
		"condoride.auth.allow-ephemeral-signing-key=true", "condoride.identity.otp.pepper=test-pepper",
		"condoride.sms.provider=dev-inbox", "condoride.push.provider=dev-inbox",
		// Tests of the delivery say when it runs.
		"condoride.notification.deliver-at-once=false", "condoride.safety.deliver-at-once=false",
		"condoride.safety.desk-phones=+251900000001", "condoride.routing.provider=straight-line",
		// Counted again for every request, so that a test sees what it has just done.
		"condoride.demand.board-age=0s",
		// Tests read the levels themselves (platform.metrics.Levels).
		"spring.test.metrics.export=true", "condoride.metrics.token=test-metrics-token", "condoride.metrics.refresh=0s",
		// The server plays the payment provider, and tests say when it is asked.
		// Off as delivered; most tests book in cash, and those of the switch turn it off (RuleChanges).
		"condoride.payments.cash=true", "condoride.payments.test-provider=true", "condoride.payments.check-at-once=false",
		"condoride.settlement.deposits.enabled=true",
		// Files live in memory (platform.storage.InMemoryObjectStorage).
		"condoride.storage.provider=in-memory-test",
		// Test-only: the publicly known development key (FieldCipher.DEV_KEY_BASE64).
		"condoride.crypto.data-encryption-key=TE9DQUwtREVWLU9OTFktZGF0YS1lbmNyeXB0aW9uISE=" })
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ExtendWith(RateLimitIsolation.class)
public @interface IntegrationTest {

	/** {@code RANDOM_PORT} for tests that need a real connection (WebSocket); a context of its own. */
	@AliasFor(annotation = SpringBootTest.class)
	WebEnvironment webEnvironment() default WebEnvironment.MOCK;

}
