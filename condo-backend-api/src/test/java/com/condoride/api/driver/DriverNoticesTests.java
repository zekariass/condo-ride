package com.condoride.api.driver;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.driver.DriverApi.Driver;
import com.condoride.api.driver.application.DriverEvents.DocumentExpired;
import com.condoride.api.driver.application.DriverEvents.DocumentExpiring;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.notification.StoredMessages;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.condoride.api.settlement.application.SettlementEvents.DriverCashEligibilityChanged;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.driver.DriverApi.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What drivers are told about their application, their documents and their commission. */
@IntegrationTest
class DriverNoticesTests {

	private static final String REASON = "{\"reason\":\"Not readable\"}";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	InMemoryObjectStorage storage;

	@Autowired
	ApplicationEventPublisher events;

	@Autowired
	TransactionTemplate tx;

	private DriverApi api;

	private StoredMessages messages;

	@BeforeEach
	void setUp() {
		api = new DriverApi(mvc, db, tokens, storage);
		messages = new StoredMessages(db);
	}

	private void decide(Driver driver, String decision, String body) throws Exception {
		api.officer(post("/admin/v1/drivers/" + driver.id() + "/" + decision), body).andExpect(status().isOk());
	}

	private void rejectFirst(Driver driver, String documentStatus) throws Exception {
		String id = JsonPath.<java.util.List<String>>read(api.detail(driver),
				"$.documents[?(@.document.status == '" + documentStatus + "')].document.id")
			.getFirst();
		api.officer(post("/admin/v1/documents/" + id + "/reject"), REASON).andExpect(status().isOk());
	}

	@Test
	void theReviewOfAnApplicationIsOneMessage() throws Exception {
		Driver driver = api.submitted();
		assertThat(messages.to(driver.id())).as("their own doing").isEmpty();
		decide(driver, "start-review", "");
		rejectFirst(driver, "PENDING");
		assertThat(messages.to(driver.id())).as("nothing to do for the driver yet").isEmpty();
		decide(driver, "request-changes", "{\"note\":\"Not readable\"}");
		assertThat(messages.to(driver.id())).containsExactly("DRIVER_CHANGES_REQUESTED");
		assertThat(messages.params(driver.id(), "DRIVER_CHANGES_REQUESTED")).as("the officer's words").isEqualTo("{}");
		assertThat(messages.target(driver.id(), "DRIVER_CHANGES_REQUESTED"))
			.isEqualTo("DRIVER_APPLICATION " + driver.id());
	}

	@Test
	void approvalSuspensionAndADocumentRejectedLater() throws Exception {
		Driver driver = api.approved();
		rejectFirst(driver, "APPROVED");
		assertThat(messages.to(driver.id())).containsExactly("DRIVER_APPROVED", "DOCUMENT_REJECTED");
		assertThat(messages.params(driver.id(), "DOCUMENT_REJECTED")).contains("word").doesNotContain("readable");
		decide(driver, "suspend", REASON);
		assertThat(messages.to(driver.id())).endsWith("DRIVER_SUSPENDED").hasSize(3);

		Driver refused = api.submitted();
		decide(refused, "start-review", "");
		decide(refused, "reject", REASON);
		assertThat(messages.to(refused.id())).containsExactly("DRIVER_REJECTED");
	}

	@Test
	void expiringDocumentsAndCommission() throws Exception {
		Driver driver = api.user();
		Instant now = Instant.now();
		for (Object event : new Object[] {
				new DocumentExpiring(UUID.randomUUID(), UUID.randomUUID(), driver.id(), null, DocumentType.DRIVING_LICENCE,
						today().plusDays(14), 14, 14, now),
				new DocumentExpired(UUID.randomUUID(), UUID.randomUUID(), driver.id(), null, DocumentType.DRIVING_LICENCE,
						today().minusDays(1), now),
				new DriverCashEligibilityChanged(UUID.randomUUID(), driver.id(), false, "MAX_RIDES", "RIDE_COMPLETED", 10,
						123_450, now),
				new DriverCashEligibilityChanged(UUID.randomUUID(), driver.id(), true, null, "PAYMENT_RECEIVED", 0, 0, now) }) {
			tx.executeWithoutResult(status -> events.publishEvent(event));
			messages.to(driver.id());
		}
		assertThat(messages.to(driver.id())).containsExactly("DOCUMENT_EXPIRING", "DOCUMENT_EXPIRED", "CASH_PAUSED",
				"CASH_RESTORED");
		assertThat(messages.params(driver.id(), "DOCUMENT_EXPIRING")).contains("DRIVING_LICENCE", "14");
		assertThat(messages.params(driver.id(), "CASH_PAUSED")).contains("123450");
		assertThat(messages.target(driver.id(), "CASH_PAUSED")).isEqualTo("DRIVER_WALLET " + driver.id());
	}

}
