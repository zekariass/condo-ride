package com.condoride.api.settlement.application.finance;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.storage.InMemoryObjectStorage;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.settlement.application.finance.FinanceFixture.Debtor;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;

import static com.condoride.api.settlement.application.finance.FinanceFixture.PDF;
import static com.condoride.api.settlement.application.finance.FinanceFixture.body;
import static com.condoride.api.settlement.application.finance.FinanceFixture.limits;
import static com.condoride.api.settlement.application.finance.FinanceFixture.reason;
import static com.condoride.api.settlement.application.finance.FinanceFixture.reference;
import static com.condoride.api.settlement.application.finance.FinanceFixture.requested;
import static com.condoride.api.settlement.application.finance.FinanceFixture.settlement;
import static com.condoride.api.settlement.application.finance.FinanceFixture.today;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What finance officers ask for, from the request to what it does once approved; receipts and references. */
@IntegrationTest
class FinanceRequestTests {

	private static final String END = "{\"end\":true,\"reason\":\"No longer needed\"}";

	@Autowired
	FinanceFixture finance;

	@Autowired
	InMemoryObjectStorage storage;

	@Autowired
	TransferEvidence evidence;

	Staff officer;

	Staff approver;

	@BeforeEach
	void setUp() {
		officer = finance.staff("FINANCE_OFFICER");
		approver = finance.staff("FINANCE_APPROVER");
	}

	// ------------------------------------------------------------------------------------------------ transfers

	@Test
	void aTransferPaysTheOldestRidesAndTheRestIsPrepaid() throws Exception {
		Debtor debtor = finance.owing(3000, 4000);
		String reference = "ft-9 x/" + UUID.randomUUID().toString().substring(0, 12);
		String stored = reference.replace(" ", "").toUpperCase();
		ListAppender<ILoggingEvent> log = new ListAppender<>();
		log.start();
		Logger root = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
		root.addAppender(log);
		String id = requested(finance
			.call(officer, "POST", debtor.path() + "/settlements", settlement(8000, reference, finance.receipt(officer)))
			.andExpect(jsonPath("$.type").value("MANUAL_SETTLEMENT"))
			.andExpect(jsonPath("$.target.id").value(debtor.id().toString()))
			.andExpect(jsonPath("$.target.label").value("Abel Tesfaye"))
			.andExpect(jsonPath("$.reason").value("Bank transfer received"))
			.andExpect(jsonPath("$.details.amount.amountMinor").value(8000))
			.andExpect(jsonPath("$.details.method").value("BANK_TRANSFER"))
			.andExpect(jsonPath("$.details.reference").value(stored))
			.andExpect(jsonPath("$.details.paidOn").value(today().toString()))
			.andExpect(jsonPath("$.details.evidenceUrlAvailable").value(true))
			.andExpect(jsonPath("$.details.outstanding.amountMinor").value(7000)));

		finance.approve(approver, id).andExpect(status().isOk());

		assertThat(finance.owed(debtor)).isZero();
		assertThat(finance.prepaid(debtor)).isEqualTo(1000);
		assertThat(finance.db.fetchValue("SELECT string_agg(coalesce(before::text, '') || after::text || coalesce(reason, ''), "
				+ "'') FROM admin.audit_logs WHERE target_id = ?", id)
			.toString()).contains("MANUAL_SETTLEMENT").doesNotContain(stored).doesNotContain("Abel");
		root.detachAppender(log);
		assertThat(log.list).extracting(ILoggingEvent::getFormattedMessage)
			.noneMatch(line -> line.contains(stored) || line.contains("storage.test"));
	}

	@Test
	void transfersAreCheckedBeforeAnybodyIsAsked() throws Exception {
		Debtor debtor = finance.owing(3000);
		String path = debtor.path() + "/settlements";
		UUID receipt = finance.receipt(officer);
		String good = settlement(3000, reference(), receipt);
		for (String bad : List.of(good.replace(":3000,", ":99,"), good.replace(":3000,", ":10000001,"),
				good.replace("\"ETB\"", "\"USD\""), good.replace(today().toString(), today().plusDays(1).toString()),
				good.replace(today().toString(), today().minusDays(61).toString()), settlement(3000, "a", receipt),
				settlement(3000, "FT<script>", receipt), good.replace("BANK_TRANSFER", "CASH"),
				good.replace(receipt.toString(), UUID.randomUUID().toString()))) {
			finance.call(officer, "POST", path, bad)
				.andExpect(status().isBadRequest());
		}
		finance.call(officer, "POST", "/cash-positions/" + UUID.randomUUID() + "/settlements", good)
			.andExpect(status().isNotFound());
		finance.call(officer, "POST", path, good.replace(today().toString(), today().minusDays(60).toString()))
			.andExpect(status().isAccepted());
	}

	@Test
	void aReferenceIsUsedOnceUntilItsRequestComesToNothing() throws Exception {
		Debtor first = finance.owing(3000);
		Debtor second = finance.owing(3000);
		String reference = reference();
		String id = requested(finance.call(officer, "POST", first.path() + "/settlements",
				settlement(3000, reference, finance.receipt(officer))));
		UUID receipt = finance.receipt(officer);
		String again = settlement(3000, reference.toLowerCase(), receipt);

		finance.call(officer, "POST", second.path() + "/settlements", again)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("REFERENCE_ALREADY_USED"));
		// Banks and telebirr number their transfers independently of each other.
		String telebirr = requested(finance.call(officer, "POST", second.path() + "/settlements",
				settlement(3000, reference, finance.receipt(officer)).replace("BANK_TRANSFER", "TELEBIRR")));
		finance.decide(officer, telebirr, "withdraw").andExpect(status().isOk());

		finance.decide(approver, id, "reject").andExpect(status().isOk());
		String retry = requested(finance.call(officer, "POST", second.path() + "/settlements", again));
		finance.approve(approver, retry).andExpect(status().isOk());
		finance.call(officer, "POST", first.path() + "/settlements", settlement(3000, reference, finance.receipt(officer)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("REFERENCE_ALREADY_USED"));
	}

	@RepeatedTest(5)
	void oneOfTwoRequestsWithTheSameReferenceWins() throws Exception {
		String reference = reference();
		Callable<Integer> one = settle(finance.owing(3000), reference);
		Callable<Integer> two = settle(finance.owing(3000), reference);
		int before = storage.size();

		assertThat(RideFixtures.together(List.of(one, two))).containsExactlyInAnyOrder(202, 409);

		assertThat(finance.db.fetchCount(org.jooq.impl.DSL.table("admin.approval_requests"),
				org.jooq.impl.DSL.condition("payload ->> 'reference' = ?", reference))).isEqualTo(1);
		// The winner's checked copy; the loser's is gone.
		assertThat(storage.size()).isEqualTo(before + 1);
	}

	private Callable<Integer> settle(Debtor debtor, String reference) throws Exception {
		Staff somebody = finance.staff("FINANCE_OFFICER");
		String json = settlement(3000, reference, finance.receipt(somebody));
		return () -> finance.call(somebody, "POST", debtor.path() + "/settlements", json)
			.andReturn()
			.getResponse()
			.getStatus();
	}

	// ------------------------------------------------------------------------------------------------ receipts

	@Test
	void onlyRealFilesOfTheRequesterAreAccepted() throws Exception {
		Debtor debtor = finance.owing(3000);
		String path = debtor.path() + "/settlements";
		int before = storage.size();
		UUID missing = finance.upload(officer, "application/pdf", PDF.length, null);
		UUID otherSize = finance.upload(officer, "application/pdf", PDF.length + 1, PDF);
		UUID otherType = finance.upload(officer, "image/png", PDF.length, PDF);
		UUID somebodyElses = finance.receipt(finance.staff("FINANCE_OFFICER"));

		finance.call(officer, "POST", path, settlement(3000, reference(), missing))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		for (UUID bad : List.of(otherSize, otherType, somebodyElses)) {
			finance.call(officer, "POST", path, settlement(3000, reference(), bad))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("evidenceId"));
		}
		assertThat(storage.size()).as("no copies left behind").isEqualTo(before + 3);

		UUID used = finance.receipt(officer);
		requested(finance.call(officer, "POST", path, settlement(3000, reference(), used)));
		finance.call(officer, "POST", finance.owing(3000).path() + "/settlements", settlement(3000, reference(), used))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value("This file already belongs to a request. Upload it again."));
	}

	@Test
	void uploadsAreLimitedInTypeAndSize() throws Exception {
		for (String bad : List.of("{\"contentType\":\"image/gif\",\"sizeBytes\":10}",
				"{\"contentType\":\"application/pdf\",\"sizeBytes\":10485761}",
				"{\"contentType\":\"application/pdf\",\"sizeBytes\":0}", "{}")) {
			finance.call(officer, "POST", "/finance/evidence", bad).andExpect(status().isBadRequest());
		}
	}

	@Test
	void theReceiptIsShownThroughAShortLinkAndTheViewIsAudited() throws Exception {
		Debtor debtor = finance.owing(3000);
		String id = finance.settlementRequest(officer, debtor, 3000);

		String link = body(finance.call(approver, "GET", "/approvals/" + id + "/evidence", null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.contentType").value("application/pdf")));
		assertThat(Instant.parse(JsonPath.read(link, "$.expiresAt")))
			.isBetween(Instant.now().plusSeconds(200), Instant.now().plusSeconds(301));
		assertThat((String) JsonPath.read(link, "$.url")).contains("/evidence/");
		assertThat(finance.audit(id)).containsExactly("APPROVAL_REQUESTED:-", "APPROVAL_EVIDENCE_VIEWED:FINANCE_APPROVER");

		String limits = requested(finance.call(officer, "POST", debtor.path() + "/limits", limits(5, 50_000)));
		finance.call(approver, "GET", "/approvals/" + limits + "/evidence", null).andExpect(status().isNotFound());
	}

	@Test
	void theCleanUpKeepsWhatBelongsToARequest() throws Exception {
		Debtor debtor = finance.owing(3000);
		String id = finance.settlementRequest(officer, debtor, 3000);
		UUID unused = finance.receipt(officer);
		UUID fresh = finance.receipt(officer);
		finance.db.execute("UPDATE settlement.transfer_evidence SET created_at = created_at - interval '25 hours', "
				+ "attached_at = attached_at WHERE id = ? OR approval_id = ?::uuid", unused, id);

		evidence.cleanUp();

		String remaining = "SELECT count(*) FROM settlement.transfer_evidence WHERE id = ?";
		assertThat(finance.db.fetchValue(remaining, unused)).isEqualTo(0L);
		assertThat(finance.db.fetchValue(remaining, fresh)).isEqualTo(1L);
		var kept = finance.db.fetchSingle("SELECT upload_key, storage_key FROM settlement.transfer_evidence "
				+ "WHERE approval_id = ?::uuid", id);
		assertThat(kept.get("upload_key")).isNull();
		assertThat(storage.contains(kept.get("storage_key", String.class))).isTrue();
		finance.call(approver, "GET", "/approvals/" + id + "/evidence", null).andExpect(status().isOk());
	}

	// ------------------------------------------------------------------------------------------------ single rides

	@Test
	void aReversalGivesBackWhatWasPaid() throws Exception {
		Debtor debtor = finance.owing(3000, 4000);
		finance.approve(approver, finance.settlementRequest(officer, debtor, 7000)).andExpect(status().isOk());
		String path = "/liabilities/" + finance.liability(debtor, 0) + "/reversal";

		String id = requested(finance.call(officer, "POST", path, reason("The ride never happened"))
			.andExpect(jsonPath("$.type").value("LIABILITY_REVERSAL"))
			.andExpect(jsonPath("$.target.type").value("LIABILITY"))
			.andExpect(jsonPath("$.target.label").value("Abel Tesfaye"))
			.andExpect(jsonPath("$.details.rideId").value(debtor.rides().getFirst().toString()))
			.andExpect(jsonPath("$.details.routeCode").isNotEmpty())
			.andExpect(jsonPath("$.details.amount.amountMinor").value(3000))
			.andExpect(jsonPath("$.details.outstanding.amountMinor").value(0)));
		finance.call(officer, "POST", path, reason("The ride never happened")).andExpect(status().isConflict());
		finance.approve(approver, id).andExpect(status().isOk());

		assertThat(finance.prepaid(debtor)).isEqualTo(3000);
		finance.call(officer, "POST", path, reason("The ride never happened"))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value("This commission is already closed."));
	}

	@Test
	void aWriteOffGivesUpWhatIsStillOwed() throws Exception {
		Debtor debtor = finance.owing(3000, 4000);
		String path = "/liabilities/" + finance.liability(debtor, 1) + "/write-off";
		finance.call(officer, "POST", path, reason("no")).andExpect(status().isBadRequest());
		finance.call(officer, "POST", path, reason("         a")).andExpect(status().isBadRequest());

		String id = requested(finance.call(officer, "POST", path, reason("The driver has left")));
		finance.approve(approver, id).andExpect(status().isOk());

		assertThat(finance.owed(debtor)).isEqualTo(3000);
		finance.call(officer, "POST", path, reason("The driver has left")).andExpect(status().isConflict());
		finance.call(officer, "POST", "/liabilities/" + UUID.randomUUID() + "/write-off", reason("The driver has left"))
			.andExpect(status().isNotFound());
	}

	// ------------------------------------------------------------------------------------------------ limits and overrides

	@Test
	void anOverrideAllowsCashAndCanBeEnded() throws Exception {
		Debtor debtor = finance.owing(100_000);
		position(debtor, "RESTRICTED");
		String path = debtor.path() + "/override";
		finance.call(officer, "POST", path, END)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value("This driver has no active override."));
		for (Duration bad : List.of(Duration.ofMinutes(-1), Duration.ofDays(31))) {
			finance.call(officer, "POST", path, override(Instant.now().plus(bad))).andExpect(status().isBadRequest());
		}
		for (String bad : List.of(reason("Neither of them"), END.replace("true", "false"),
				override(Instant.now().plusSeconds(3600)).replace("{", "{\"end\":true,"))) {
			finance.call(officer, "POST", path, bad)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.errors[0].field").value("until"));
		}

		String id = requested(finance.call(officer, "POST", path, override(Instant.now().plus(Duration.ofDays(3))))
			.andExpect(jsonPath("$.details.until").exists())
			.andExpect(jsonPath("$.details.currentMaxAmount.amountMinor").value(100_000)));
		position(debtor, "RESTRICTED");
		finance.approve(approver, id).andExpect(status().isOk());
		position(debtor, "OVERRIDE");

		String end = requested(finance.call(officer, "POST", path, END)
			.andExpect(jsonPath("$.details.until").doesNotExist()));
		finance.approve(approver, end).andExpect(status().isOk());
		position(debtor, "RESTRICTED");
	}

	@Test
	void anOverrideThatEndedBeforeTheApprovalStaysOpen() throws Exception {
		Debtor debtor = finance.owing(100_000);
		Instant until = Instant.now().plusSeconds(2);
		String id = requested(finance.call(officer, "POST", debtor.path() + "/override", override(until)));
		Thread.sleep(Duration.between(Instant.now(), until).plusMillis(100));

		finance.approve(approver, id)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		finance.call(approver, "GET", "/approvals/" + id, null).andExpect(jsonPath("$.status").value("PENDING"));
		position(debtor, "RESTRICTED");
	}

	private static String override(Instant until) {
		return "{\"until\":\"" + until + "\",\"reason\":\"Pays on Friday\"}";
	}

	private void position(Debtor debtor, String state) throws Exception {
		finance.call(officer, "GET", debtor.path(), null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.state").value(state));
	}

	@Test
	void aDriverGetsLimitsOfTheirOwnAndTheGeneralOnesBack() throws Exception {
		Debtor debtor = finance.owing(60_000);
		String path = debtor.path() + "/limits";
		position(debtor, "OK");
		for (String bad : List.of(reason("Agreed with operations"), limits(0, 50_000), limits(101, 50_000), limits(5, 9_999),
				limits(5, 10_000_001), "{\"useGeneral\":true,\"maxRides\":3,\"reason\":\"Agreed with operations\"}")) {
			finance.call(officer, "POST", path, bad).andExpect(status().isBadRequest());
		}
		String general = "{\"useGeneral\":true,\"reason\":\"Agreed with operations\"}";
		finance.call(officer, "POST", path, general)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value("This driver already has the general limits."));

		String id = requested(finance.call(officer, "POST", path, limits(5, 50_000))
			.andExpect(jsonPath("$.details.maxRides").value(5))
			.andExpect(jsonPath("$.details.maxAmount.amountMinor").value(50_000))
			.andExpect(jsonPath("$.details.currentMaxRides").value(10)));
		finance.approve(approver, id).andExpect(status().isOk());
		position(debtor, "RESTRICTED");
		finance.call(officer, "GET", debtor.path(), null)
			.andExpect(jsonPath("$.ownLimits").value(true))
			.andExpect(jsonPath("$.maxRides").value(5));

		String back = requested(finance.call(officer, "POST", path, general)
			.andExpect(jsonPath("$.details.maxRides").doesNotExist()));
		finance.approve(approver, back).andExpect(status().isOk());
		position(debtor, "OK");
		finance.call(officer, "GET", debtor.path(), null).andExpect(jsonPath("$.ownLimits").value(false));
	}

	@Test
	void theGeneralLimitsCountForEverybodyWithoutTheirOwn() throws Exception {
		Debtor general = finance.owing(60_000);
		Debtor own = finance.owing(60_000);
		int withOwn = JsonPath.read(body(finance.call(officer, "GET", "/cash-limits", null)), "$.driversWithOwnLimits");
		finance
			.approve(approver, requested(finance.call(officer, "POST", own.path() + "/limits", limits(20, 200_000))))
			.andExpect(status().isOk());

		String id = requested(finance.call(officer, "POST", "/cash-limits", limits(8, 50_000))
			.andExpect(jsonPath("$.target.type").value("GENERAL"))
			.andExpect(jsonPath("$.target.label").value("All drivers"))
			.andExpect(jsonPath("$.details.currentMaxRides").value(10)));
		try {
			finance.call(approver, "GET", "/cash-limits", null)
				.andExpect(jsonPath("$.maxRides").value(10))
				.andExpect(jsonPath("$.pending.id").value(id))
				.andExpect(jsonPath("$.warningAtPercent").value(80))
				.andExpect(jsonPath("$.driversWithOwnLimits").value(withOwn + 1));
			finance.approve(approver, id).andExpect(status().isOk());
			finance.call(approver, "GET", "/cash-limits", null)
				.andExpect(jsonPath("$.maxRides").value(8))
				.andExpect(jsonPath("$.maxAmount.amountMinor").value(50_000))
				.andExpect(jsonPath("$.since").exists())
				.andExpect(jsonPath("$.pending").doesNotExist());
			position(general, "RESTRICTED");
			position(own, "OK");
		}
		finally {
			// The database is shared with the other tests, which expect the configured limits.
			finance
				.approve(approver, requested(finance.call(officer, "POST", "/cash-limits", limits(10, 100_000))))
				.andExpect(status().isOk());
		}
		position(general, "OK");
	}

}
