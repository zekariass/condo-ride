package com.condoride.api.platform.metrics;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.platform.security.AccessTokens;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Numbers for the monitoring: who may read them, what is in them, and what must not be. */
@IntegrationTest
class MetricsTests {

	private static final String PAGE = "/actuator/prometheus";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	AccessTokens tokens;

	@Autowired
	MeterRegistry registry;

	@Autowired
	Tally tally;

	@Autowired
	Levels levels;

	@Test
	void onlyTheMonitoringReadsTheNumbers() throws Exception {
		mvc.perform(get(PAGE)).andExpect(status().isUnauthorized());
		mvc.perform(get(PAGE).header(HttpHeaders.AUTHORIZATION, "Bearer something-else"))
			.andExpect(status().isUnauthorized());
		mvc.perform(get(PAGE).header(HttpHeaders.AUTHORIZATION, "test-metrics-token"))
			.andExpect(status().isUnauthorized());
		mvc.perform(get(PAGE).header(HttpHeaders.AUTHORIZATION, "Bearer " + passenger()))
			.andExpect(status().isUnauthorized());
		mvc.perform(get(PAGE).header(HttpHeaders.AUTHORIZATION, new StaffTokens(db, tokens).staffToken("PLATFORM_ADMIN")))
			.andExpect(status().isUnauthorized());
		assertThat(page()).contains("jvm_memory_used_bytes", "hikaricp_connections_active");
	}

	@Test
	void whatHasNotHappenedYetIsThereAsZero() throws Exception {
		assertThat(page()).contains("condoride_bookings_total{from=\"PENDING_DRIVER_APPROVAL\",to=\"REJECTED\"}",
				"condoride_sms_total{kind=\"help\",outcome=\"failed\"}", "condoride_sms_total{kind=\"code\",outcome=\"failed\"}");
	}

	@Test
	void theTokenOpensNothingElse() throws Exception {
		for (String path : List.of("/v1/me", "/admin/v1/approvals", "/actuator/metrics", "/actuator")) {
			mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, "Bearer test-metrics-token"))
				.andExpect(status().isUnauthorized());
		}
	}

	@Test
	void anEmptyTokenOpensNothing() {
		assertThat(new MetricsProperties("", Duration.ZERO).on()).isFalse();
		assertThat(new MetricsProperties("secret-token", Duration.ZERO).toString()).doesNotContain("secret");
	}

	@Test
	void whatIsRolledBackDoesNotCount() {
		String name = "condoride.test." + UUID.randomUUID();
		tx.executeWithoutResult(status -> {
			tally.count(name, "outcome", "x");
			status.setRollbackOnly();
		});
		assertThat(registry.find(name).counter()).isNull();
		tx.executeWithoutResult(status -> {
			tally.count(name, "outcome", "x");
			assertThat(registry.find(name).counter()).isNull();
		});
		tally.count(name, "outcome", "x");
		assertThat(registry.get(name).tag("outcome", "x").counter().count()).isEqualTo(2);
	}

	@Test
	void readsWhatWaits() throws Exception {
		UUID stuck = UUID.randomUUID();
		db.execute("INSERT INTO platform.event_publication (id, listener_id, event_type, serialized_event, publication_date) "
				+ "VALUES (?, 'none', 'none', '{}', now() - interval '3 hours')", stuck);
		try {
			levels.read();
			assertThat(value("condoride_outbox_oldest_seconds")).isGreaterThanOrEqualTo(3 * 3600);
			assertThat(value("condoride_outbox_waiting")).isGreaterThanOrEqualTo(1);
		}
		finally {
			db.execute("DELETE FROM platform.event_publication WHERE id = ?", stuck);
		}
		assertThat(value("condoride_messages_late_seconds")).isGreaterThanOrEqualTo(0);
		assertThat(value("condoride_bookings_lapsed")).isGreaterThanOrEqualTo(0);
		assertThat(value("condoride_rides_in_progress")).isGreaterThanOrEqualTo(0);
		assertThat(value("condoride_rides_overdue")).isGreaterThanOrEqualTo(0);
	}

	/** An old value would look as if all were well. */
	@Test
	void whatCannotBeReadHasNoValueAndDoesNotHideTheOthers() {
		SimpleMeterRegistry own = new SimpleMeterRegistry();
		boolean[] down = { false };
		Levels some = new Levels(List.of(new Level("a", "", () -> {
			if (down[0]) {
				throw new IllegalStateException("no database");
			}
			return 7;
		}), new Level("b", "", () -> 1)), new MetricsProperties("x", Duration.ZERO), own);
		assertThat(own.get("a").gauge().value()).isNaN();
		some.read();
		assertThat(own.get("a").gauge().value()).isEqualTo(7);
		down[0] = true;
		some.read();
		assertThat(own.get("a").gauge().value()).isNaN();
		assertThat(own.get("b").gauge().value()).isEqualTo(1);
	}

	@Test
	void requestsAreCountedByPatternAndRefusalsByCode() throws Exception {
		UUID ride = UUID.randomUUID();
		mvc.perform(get("/v1/rides/" + ride).header(HttpHeaders.AUTHORIZATION, "Bearer " + passenger()))
			.andExpect(status().isNotFound());
		mvc.perform(get("/public/v1/trip-shares/a-secret-link")).andExpect(status().isNotFound());
		String page = page();
		assertThat(page).contains("condoride_refusals_total{code=\"NOT_FOUND\"}")
			.contains("http_server_requests_seconds_bucket")
			.doesNotContain(ride.toString(), "a-secret-link");
		assertThat(Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-|\\+?2519\\d{8}").matcher(page.replaceAll("condoride_test_\\S+", ""))
			.find()).as("an id or a phone number in the numbers").isFalse();
	}

	private String page() throws Exception {
		return mvc.perform(get(PAGE).header(HttpHeaders.AUTHORIZATION, "Bearer test-metrics-token"))
			.andExpect(status().isOk())
			.andReturn()
			.getResponse()
			.getContentAsString();
	}

	private double value(String name) throws Exception {
		return page().lines()
			.filter(line -> line.startsWith(name + " "))
			.mapToDouble(line -> Double.parseDouble(line.substring(name.length() + 1)))
			.findFirst()
			.orElseThrow(() -> new AssertionError(name + " is missing"));
	}

	private String passenger() {
		return tokens.issueForUser(UUID.randomUUID(), List.of("PASSENGER", "DRIVER")).value();
	}

}
