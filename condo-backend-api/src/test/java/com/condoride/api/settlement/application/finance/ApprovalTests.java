package com.condoride.api.settlement.application.finance;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.admin.application.ApprovalDesk;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.settlement.application.finance.FinanceFixture.Debtor;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

import static com.condoride.api.settlement.application.finance.FinanceFixture.body;
import static com.condoride.api.settlement.application.finance.FinanceFixture.reason;
import static com.condoride.api.settlement.application.finance.FinanceFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** One asks, somebody else decides: dual control, races, expiry, refusals of the handler and the list. */
@IntegrationTest
class ApprovalTests {

	@Autowired
	FinanceFixture finance;

	@Autowired
	ApprovalDesk desk;

	Staff officer;

	Staff approver;

	@BeforeEach
	void setUp() {
		officer = finance.staff("FINANCE_OFFICER");
		approver = finance.staff("FINANCE_APPROVER");
	}

	@Test
	void anApprovedRequestIsCarriedOutAtOnce() throws Exception {
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(officer, debtor, 3000);
		assertThat(finance.owed(debtor)).isEqualTo(5000);

		finance.call(officer, "GET", "/approvals/" + id, null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.mine").value(true))
			.andExpect(jsonPath("$.version").value(0))
			.andExpect(jsonPath("$.decidedBy").doesNotExist());
		finance.approve(approver, id)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("EXECUTED"))
			.andExpect(jsonPath("$.mine").value(false))
			.andExpect(jsonPath("$.version").value(1))
			.andExpect(jsonPath("$.requestedBy.id").value(officer.id().toString()))
			.andExpect(jsonPath("$.decidedBy.id").value(approver.id().toString()))
			.andExpect(jsonPath("$.decidedBy.name").value("Test Staff"))
			.andExpect(jsonPath("$.decidedAt").exists());

		assertThat(finance.owed(debtor)).isEqualTo(2000);
		assertThat(finance.audit(id)).containsExactly("APPROVAL_REQUESTED:-", "APPROVAL_APPROVED:FINANCE_APPROVER");
		finance.approve(approver, id)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
	}

	@Test
	void nobodyDecidesOnTheirOwnRequestWhateverTheirRoles() throws Exception {
		Staff both = finance.staff("FINANCE_OFFICER", "FINANCE_APPROVER");
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(both, debtor, 5000);

		for (String decision : List.of("approve", "reject")) {
			finance.decide(both, id, decision)
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("OWN_REQUEST"));
		}
		assertThat(finance.owed(debtor)).isEqualTo(5000);
		assertThat(finance.audit(id)).hasSize(1);
		finance.approve(finance.staff("FINANCE_OFFICER", "FINANCE_APPROVER"), id).andExpect(status().isOk());
		assertThat(finance.owed(debtor)).isZero();
	}

	@Test
	void theDatabaseRefusesASelfApprovalToo() throws Exception {
		String id = finance.settlementRequest(officer, finance.owing(5000), 5000);
		org.assertj.core.api.Assertions
			.assertThatThrownBy(() -> finance.db.execute("UPDATE admin.approval_requests SET status = 'EXECUTED', "
					+ "decided_by = requested_by, decided_at = now() WHERE id = ?::uuid", id))
			.hasMessageContaining("approval_requests_decider_check");
	}

	@Test
	void aRejectionNeedsAReasonAndChangesNothing() throws Exception {
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(officer, debtor, 5000);

		finance.call(approver, "POST", "/approvals/" + id + "/reject", "{\"version\":0,\"reason\":\"    no\"}")
			.andExpect(status().isBadRequest());
		finance.decide(approver, id, "reject")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("REJECTED"))
			.andExpect(jsonPath("$.decisionReason").value("Not on the statement"));
		assertThat(finance.owed(debtor)).isEqualTo(5000);
		assertThat(finance.audit(id)).containsExactly("APPROVAL_REQUESTED:-", "APPROVAL_REJECTED:FINANCE_APPROVER");
	}

	@Test
	void onlyTheRequesterWithdraws() throws Exception {
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(officer, debtor, 5000);

		for (Staff other : List.of(approver, finance.staff("FINANCE_OFFICER"))) {
			finance.decide(other, id, "withdraw")
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_OWNER"));
		}
		finance.decide(officer, id, "withdraw")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.status").value("WITHDRAWN"));
		finance.approve(approver, id).andExpect(status().isConflict());
		assertThat(finance.owed(debtor)).isEqualTo(5000);
		assertThat(finance.audit(id)).containsExactly("APPROVAL_REQUESTED:-", "APPROVAL_WITHDRAWN:FINANCE_OFFICER");
	}

	@Test
	void aWrongVersionAndAnUnknownRequestAreRefused() throws Exception {
		String id = finance.settlementRequest(officer, finance.owing(5000), 5000);
		finance.call(approver, "POST", "/approvals/" + id + "/approve", "{\"version\":3}")
			.andExpect(status().isPreconditionFailed())
			.andExpect(jsonPath("$.code").value("PRECONDITION_FAILED"));
		finance.call(approver, "POST", "/approvals/" + id + "/approve", "{}").andExpect(status().isBadRequest());
		finance.approve(approver, UUID.randomUUID().toString()).andExpect(status().isNotFound());
		finance.call(approver, "GET", "/approvals/" + UUID.randomUUID(), null).andExpect(status().isNotFound());
	}

	@Test
	void theSameAnswerComesBackForTheSameKey() throws Exception {
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(officer, debtor, 3000);
		String key = UUID.randomUUID().toString();
		String path = "/approvals/" + id + "/approve";
		String first = body(finance.call(approver, "POST", path, "{\"version\":0}", key).andExpect(status().isOk()));
		String second = body(finance.call(approver, "POST", path, "{\"version\":0}", key).andExpect(status().isOk()));
		assertThat(second).isEqualTo(first);
		assertThat(finance.owed(debtor)).isEqualTo(2000);
	}

	@RepeatedTest(5)
	void oneOfTwoApproversWins() throws Exception {
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(officer, debtor, 3000);
		Staff second = finance.staff("FINANCE_APPROVER");

		List<Integer> answers = RideFixtures.together(List.of(decision(approver, id, "approve"), decision(second, id, "approve")));

		assertThat(answers).containsExactlyInAnyOrder(200, 409);
		assertThat(finance.owed(debtor)).isEqualTo(2000);
		assertThat(finance.audit(id)).hasSize(2);
	}

	@RepeatedTest(5)
	void approvalAndWithdrawalExcludeEachOther() throws Exception {
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(officer, debtor, 5000);

		List<Integer> answers = RideFixtures.together(List.of(decision(approver, id, "approve"), decision(officer, id, "withdraw")));

		assertThat(answers).containsExactlyInAnyOrder(200, 409);
		assertThat(finance.owed(debtor)).isEqualTo(answers.getFirst() == 200 ? 0 : 5000);
		finance.call(officer, "GET", "/approvals/" + id, null)
			.andExpect(jsonPath("$.status").value(answers.getFirst() == 200 ? "EXECUTED" : "WITHDRAWN"));
	}

	private Callable<Integer> decision(Staff staff, String id, String decision) {
		return () -> finance.decide(staff, id, decision).andReturn().getResponse().getStatus();
	}

	@Test
	void whenTheHandlerRefusesTheRequestStaysOpenAndNothingChanges() throws Exception {
		Debtor debtor = finance.owing(5000);
		String liability = "/liabilities/" + finance.liability(debtor, 0);
		String reversal = requested(finance.call(officer, "POST", liability + "/reversal", reason("The ride never happened")));
		String writeOff = requested(finance.call(officer, "POST", liability + "/write-off", reason("Driver has left")));
		finance.approve(approver, writeOff).andExpect(status().isOk());

		finance.approve(approver, reversal)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"))
			.andExpect(jsonPath("$.detail").value("This commission is already closed."));

		finance.call(approver, "GET", "/approvals/" + reversal, null)
			.andExpect(jsonPath("$.status").value("PENDING"))
			.andExpect(jsonPath("$.version").value(0));
		assertThat(finance.audit(reversal)).containsExactly("APPROVAL_REQUESTED:-");
		finance.decide(approver, reversal, "reject").andExpect(status().isOk());
	}

	@Test
	void requestsThatNobodyDecidedExpire() throws Exception {
		Debtor debtor = finance.owing(5000);
		String id = finance.settlementRequest(officer, debtor, 5000);
		age(id);

		finance.approve(approver, id)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.detail").value("Nobody decided on this request in time. Ask again."));
		assertThat(desk.expireOverdue()).isEqualTo(1);
		assertThat(desk.expireOverdue()).isZero();

		finance.call(officer, "GET", "/approvals/" + id, null)
			.andExpect(jsonPath("$.status").value("EXPIRED"))
			.andExpect(jsonPath("$.decidedBy").doesNotExist())
			.andExpect(jsonPath("$.decidedAt").exists());
		assertThat(finance.audit(id)).containsExactly("APPROVAL_REQUESTED:-", "APPROVAL_EXPIRED:-");
		assertThat(finance.owed(debtor)).isEqualTo(5000);
	}

	@Test
	void anOverdueRequestDoesNotBlockTheNextOne() throws Exception {
		Debtor debtor = finance.owing(5000);
		String first = finance.settlementRequest(officer, debtor, 5000);
		finance.call(officer, "POST", debtor.path() + "/settlements",
				FinanceFixture.settlement(5000, FinanceFixture.reference(), finance.receipt(officer)))
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		age(first);
		finance.settlementRequest(officer, debtor, 5000);
	}

	/** As if it had been made 15 days ago. */
	private void age(String id) {
		finance.db.execute("UPDATE admin.approval_requests SET requested_at = requested_at - interval '15 days', "
				+ "expires_at = expires_at - interval '15 days' WHERE id = ?::uuid", id);
	}

	@Test
	void theListIsFilteredAndPagedNewestFirst() throws Exception {
		Debtor debtor = finance.owing(5000);
		String settlement = finance.settlementRequest(officer, debtor, 1000);
		String limits = requested(finance.call(officer, "POST", debtor.path() + "/limits", FinanceFixture.limits(5, 50_000)));
		String override = requested(finance.call(officer, "POST", debtor.path() + "/override",
				"{\"until\":\"%s\",\"reason\":\"Pays on Friday\"}".formatted(RideFixtures.morning(3))));
		finance.approve(approver, limits).andExpect(status().isOk());

		String all = "/approvals?targetId=" + debtor.id();
		finance.call(approver, "GET", all, null)
			.andExpect(jsonPath("$.items[*].id").value(contains(override, limits, settlement)))
			.andExpect(jsonPath("$.items[0].target.type").value("DRIVER"))
			.andExpect(jsonPath("$.items[0].target.label").value("Abel Tesfaye"));
		finance.call(approver, "GET", all + "&status=PENDING", null)
			.andExpect(jsonPath("$.items[*].id").value(contains(override, settlement)));
		finance.call(approver, "GET", all + "&type=CASH_LIMITS", null)
			.andExpect(jsonPath("$.items[*].id").value(contains(limits)));
		// The settlement was asked for first but decided last.
		finance.decide(approver, settlement, "reject").andExpect(status().isOk());
		finance.call(approver, "GET", all + "&status=DECIDED", null)
			.andExpect(jsonPath("$.items[*].id").value(contains(settlement, limits)));
		String decided = body(finance.call(approver, "GET", all + "&status=DECIDED&limit=1", null));
		finance.call(approver, "GET", all + "&status=DECIDED&limit=1&cursor=" + JsonPath.read(decided, "$.nextCursor"), null)
			.andExpect(jsonPath("$.items[*].id").value(contains(limits)))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		String page = body(finance.call(approver, "GET", all + "&limit=2", null)
			.andExpect(jsonPath("$.items[*].id").value(contains(override, limits))));
		finance.call(approver, "GET", all + "&limit=2&cursor=" + JsonPath.read(page, "$.nextCursor"), null)
			.andExpect(jsonPath("$.items[*].id").value(contains(settlement)))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		finance.call(approver, "GET", all + "&cursor=nonsense", null).andExpect(status().isBadRequest());
		finance.call(approver, "GET", all + "&status=NONE", null).andExpect(status().isBadRequest());
	}

}
