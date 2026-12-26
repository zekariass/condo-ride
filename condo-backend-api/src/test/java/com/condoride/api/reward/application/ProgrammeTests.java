package com.condoride.api.reward.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.reward.application.RewardFixtures.Person;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.reward.application.RewardFixtures.cash;
import static com.condoride.api.reward.application.RewardFixtures.input;
import static com.condoride.api.reward.application.RewardFixtures.journeys;
import static com.condoride.api.reward.application.RewardFixtures.money;
import static com.condoride.api.reward.application.RewardFixtures.referral;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Staff write, start, change and end programmes (AC-21): with roles, a second person and an audit trail. */
@IntegrationTest
class ProgrammeTests {

	private static final String REASON = "{\"reason\":\"Agreed in the meeting\"}";

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	RewardListener listener;

	@Autowired
	RewardUpkeep upkeep;

	private RewardFixtures rewards;

	private Staff officer;

	@BeforeEach
	void setUp() throws Exception {
		rewards = new RewardFixtures(mvc, db, tokens, tx, listener);
		officer = rewards.officer();
	}

	@AfterEach
	void end() {
		rewards.endAll();
	}

	private ResultActions startRequest(UUID id, int version) throws Exception {
		return rewards.admin(officer, "POST", "/programmes/" + id + "/start-requests",
				"{\"version\":" + version + ",\"reason\":\"For the pilot\"}");
	}

	private List<String> audit(UUID id) {
		return db.resultQuery("SELECT action FROM admin.audit_logs WHERE target_id = ? ORDER BY at, id", id.toString())
			.fetch(0, String.class);
	}

	private void refused(String input, String... fields) throws Exception {
		List<String> named = JsonPath.read(rewards.admin(officer, "POST", "/programmes", input)
			.andExpect(status().isBadRequest())
			.andReturn()
			.getResponse()
			.getContentAsString(), "$.errors[*].field");
		assertThat(named).containsExactlyInAnyOrder(fields);
	}

	@Test
	void termsMustFitTheKind() throws Exception {
		refused(input("CASH_REWARD", 100_000), "metric", "period", "minRiders", "threshold", "amount");
		refused(cash(10_000, 3, 100_000, "\"percent\":5", "\"validDays\":5"), "percent", "validDays");
		refused(cash(10_000, 0, 100_000, "\"minRiders\":99"), "threshold", "minRiders");
		refused(cash(10_000, 3, 9_999), "budget");
		refused(journeys(5, 6_000, 3, 29_999), "budget");
		refused(cash(10_000, 3, 100_000, "\"routeIds\":[\"" + UUID.randomUUID() + "\"]",
				"\"vehicleCategories\":[\"PLANE\"]"), "routeIds", "vehicleCategories");
		refused(cash(10_000, 3, 100_000, "\"endsOn\":\"" + RewardFixtures.today().minusDays(1) + "\""), "endsOn");
		refused(input("CASHBACK", 100_000), "amount");
		refused(input("CASHBACK", 100_000, "\"percent\":5"), "maxAmount");
		refused(input("CASHBACK", 100_000, "\"percent\":5", "\"amount\":" + money(500)), "amount");
		refused(referral(3, 3_000, 2_000, 100_000, "\"routeIds\":[\"" + rewards.routeId() + "\"]"), "routeIds");
		refused(cash(10_000, 3, 100_000, "\"amount\":{\"amountMinor\":10000,\"currency\":\"USD\"}"), "amount");
	}

	@Test
	void aDraftIsStartedByASecondPersonAsItWasRead() throws Exception {
		UUID id = rewards.draft(cash(30_000, 20, 1_500_000, "\"routeIds\":[\"" + rewards.routeId() + "\"]"));
		rewards.admin(officer, "PUT", "/programmes/" + id + "?version=4", cash(30_000, 20, 1_500_000))
			.andExpect(status().isPreconditionFailed());
		rewards.admin(officer, "PUT", "/programmes/" + id + "?version=0", cash(25_000, 20, 1_500_000))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.programme.version").value(1))
			.andExpect(jsonPath("$.programme.amount.amountMinor").value(25_000))
			.andExpect(jsonPath("$.programme.routes.length()").value(0));
		startRequest(id, 0).andExpect(status().isPreconditionFailed());
		String approval = RewardFixtures.requested(startRequest(id, 1));
		startRequest(id, 1).andExpect(status().isConflict());

		rewards.admin(officer, "GET", "/programmes?audience=DRIVERS", null)
			.andExpect(jsonPath("$[0].id").value(id.toString()))
			.andExpect(jsonPath("$[0].waitingForApproval").value(true));
		rewards.admin(officer, "PUT", "/programmes/" + id + "?version=1", cash(99_000, 1, 1_500_000))
			.andExpect(status().isConflict());
		rewards.admin(officer, "DELETE", "/programmes/" + id, null).andExpect(status().isConflict());
		rewards.call(officer.bearer(), "POST", "/admin/v1/approvals/" + approval + "/approve", "{\"version\":0}")
			.andExpect(status().isForbidden());

		rewards.approve(approval)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.target.label").value("Weekly commuter"))
			.andExpect(jsonPath("$.details.amount.amountMinor").value(1_500_000))
			.andExpect(jsonPath("$.details.programmeKind").value("CASH_REWARD"));
		rewards.admin(officer, "GET", "/programmes/" + id, null)
			.andExpect(jsonPath("$.programme.status").value("ACTIVE"))
			.andExpect(jsonPath("$.programme.waitingForApproval").value(false))
			.andExpect(jsonPath("$.approvedBy").value("Test Staff"))
			.andExpect(jsonPath("$.activatedAt").isNotEmpty());
		// People rely on the terms now.
		rewards.admin(officer, "PUT", "/programmes/" + id + "?version=2", cash(10_000, 20, 1_500_000))
			.andExpect(status().isConflict());
		assertThat(audit(id)).containsExactly("REWARD_PROGRAMME_CREATED", "REWARD_PROGRAMME_CHANGED",
				"REWARD_PROGRAMME_STARTED");
	}

	@Test
	void pausingResumingAndEnding() throws Exception {
		UUID id = rewards.running(cash(10_000, 1, 100_000));
		Person driver = rewards.driver();
		rewards.admin(officer, "POST", "/programmes/" + id + "/pause", REASON)
			.andExpect(jsonPath("$.programme.status").value("PAUSED"));
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).isEmpty();
		rewards.admin(officer, "POST", "/programmes/" + id + "/resume", REASON)
			.andExpect(jsonPath("$.programme.status").value("ACTIVE"));
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).hasSize(1);
		rewards.admin(officer, "POST", "/programmes/" + id + "/end", REASON)
			.andExpect(jsonPath("$.programme.status").value("ENDED"))
			.andExpect(jsonPath("$.programme.rewarded").value(1));
		rewards.admin(officer, "POST", "/programmes/" + id + "/resume", REASON).andExpect(status().isConflict());
		rewards.admin(officer, "POST", "/programmes/" + id + "/budget-requests",
				"{\"budget\":" + money(200_000) + ",\"reason\":\"More please\"}").andExpect(status().isConflict());
	}

	@Test
	void theBudgetOnlyGoesUp() throws Exception {
		UUID id = rewards.running(cash(10_000, 1, 100_000));
		for (long budget : new long[] { 100_000, 50_000, 500_000_001 }) {
			rewards.admin(officer, "POST", "/programmes/" + id + "/budget-requests",
					"{\"budget\":" + money(budget) + ",\"reason\":\"More please\"}").andExpect(status().isBadRequest());
		}
		rewards.raiseBudget(id, 200_000);
		assertThat(rewards.state(id)).isEqualTo("ACTIVE 0 of 2000");
	}

	@Test
	void aProgrammeEndsAfterItsLastDay() throws Exception {
		UUID id = rewards.running(cash(10_000, 1, 100_000, "\"endsOn\":\"" + RewardFixtures.today() + "\""));
		upkeep.run();
		assertThat(rewards.state(id)).startsWith("ACTIVE");
		db.execute("UPDATE reward.programmes SET starts_on = current_date - 9, ends_on = current_date - 2 WHERE id = ?", id);
		upkeep.run();
		assertThat(rewards.state(id)).startsWith("ENDED");
		UUID draft = rewards.draft(cash(10_000, 1, 100_000));
		rewards.admin(officer, "DELETE", "/programmes/" + draft, null).andExpect(status().isNoContent());
		rewards.admin(officer, "GET", "/programmes/" + draft, null).andExpect(status().isNotFound());
	}

	@Test
	void rolesAndTheMonth() throws Exception {
		UUID draft = rewards.draft(cash(10_000, 1, 100_000));
		Staff operations = rewards.staff("OPERATIONS_MANAGER");
		Staff approver = rewards.approver();
		for (Staff reader : List.of(operations, approver)) {
			rewards.admin(reader, "GET", "/summary", null).andExpect(status().isOk());
			rewards.admin(reader, "GET", "/programmes/" + draft, null).andExpect(status().isOk());
		}
		rewards.admin(operations, "PUT", "/programmes/" + draft + "?version=0", cash(20_000, 1, 100_000))
			.andExpect(status().isOk());
		for (Staff other : List.of(operations, approver)) {
			rewards.admin(other, "POST", "/programmes/" + draft + "/start-requests",
					"{\"version\":1,\"reason\":\"For the pilot\"}").andExpect(status().isForbidden());
		}
		rewards.admin(approver, "POST", "/programmes", cash(20_000, 1, 100_000)).andExpect(status().isForbidden());
		for (String role : List.of("SUPPORT_AGENT", "SAFETY_OFFICER", "PLATFORM_ADMIN")) {
			rewards.admin(rewards.staff(role), "GET", "/summary", null).andExpect(status().isForbidden());
		}

		long before = month("driverRewards");
		rewards.running(cash(30_000, 1, 100_000));
		rewards.completed(rewards.driver().id(), 1);
		assertThat(month("driverRewards") - before).isEqualTo(30_000);
		assertThat(month("left")).isEqualTo(month("commission") - month("driverRewards") - month("passengerCredit"));
		rewards.admin(officer, "GET", "/summary?month=2020-01", null)
			.andExpect(jsonPath("$.commission.amountMinor").value(0))
			.andExpect(jsonPath("$.month").value("2020-01"));
		rewards.admin(officer, "GET", "/summary?month=January", null).andExpect(status().isBadRequest());
	}

	private long month(String member) throws Exception {
		return RewardFixtures.<Number>read(rewards.admin(officer, "GET", "/summary", null), "$." + member + ".amountMinor")
			.longValue();
	}

}
