package com.condoride.api.settlement.application;

import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.settlement.application.CheckViews.Check;
import com.condoride.api.settlement.application.CheckViews.Finding;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.quartz.CronTrigger;
import org.quartz.JobKey;
import org.quartz.Scheduler;
import org.quartz.TriggerKey;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The nightly checks find what is wrong and repair cash positions only (payments document §10). */
@IntegrationTest
class FinanceChecksTests {

	@Autowired
	MockMvc mvc;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	@Autowired
	TransactionTemplate tx;

	@Autowired
	RideSettlement settlement;

	@Autowired
	FinanceChecks checks;

	@Autowired
	Scheduler scheduler;

	private SettlementFixtures fixtures;

	private UUID driver;

	@BeforeEach
	void setUp() throws Exception {
		fixtures = new SettlementFixtures(mvc, db, tokens, tx, settlement);
		driver = fixtures.driver().id();
		fixtures.onlyRidesFromNowOn();
		// Other tests write positions by hand.
		checks.run();
		assertThat(found()).isEmpty();
	}

	private List<Finding> found() {
		return checks.run().lastRun().findings();
	}

	@Test
	void aWrongPositionIsRepairedWithHistory() {
		fixtures.settled(driver, 500);
		db.execute("UPDATE settlement.driver_cash_positions SET unsettled_rides_count = 12, outstanding_minor = 7, "
				+ "cash_eligible = false, restriction_reason = 'MAX_RIDES' WHERE driver_id = ?", driver);
		assertThat(found()).containsExactly(new Finding(Check.POSITIONS_MATCH_LIABILITIES, 1, 1));
		assertThat(fixtures.position(driver)).isEqualTo("1 500 OK");
		assertThat(fixtures.history(driver)).containsExactly("REPAIRED true SYSTEM");
		assertThat(found()).isEmpty();
	}

	@Test
	void aMissingPositionIsMadeAgain() {
		fixtures.settled(driver, 500);
		db.execute("DELETE FROM settlement.driver_cash_positions WHERE driver_id = ?", driver);
		assertThat(found()).containsExactly(new Finding(Check.POSITIONS_MATCH_LIABILITIES, 1, 1));
		assertThat(fixtures.position(driver)).isEqualTo("1 500 OK");
	}

	@Test
	void aWrongBalanceIsReportedAndLeftAlone() {
		fixtures.settled(driver, 500);
		String wrong = "UPDATE ledger.account_balances SET balance_minor = balance_minor + ? WHERE account_id = "
				+ "(SELECT id FROM ledger.ledger_accounts WHERE code = '1310' AND owner_id = ?)";
		db.execute(wrong, 1, driver);
		try {
			assertThat(found()).containsExactly(new Finding(Check.BALANCES_MATCH_POSTINGS, 1, 0),
					new Finding(Check.RECEIVABLES_MATCH_LIABILITIES, 1, 0));
			assertThat(found()).hasSize(2);
		}
		finally {
			db.execute(wrong, -1, driver);
		}
	}

	@Test
	void aWrongLiabilityIsReported() {
		UUID ride = fixtures.settled(driver, 500);
		db.execute("UPDATE settlement.commission_liabilities SET outstanding_minor = 499 WHERE ride_id = ?", ride);
		try {
			assertThat(found()).containsExactly(new Finding(Check.LIABILITIES_MATCH_ALLOCATIONS, 1, 0),
					new Finding(Check.RECEIVABLES_MATCH_LIABILITIES, 1, 0),
					new Finding(Check.POSITIONS_MATCH_LIABILITIES, 1, 1));
		}
		finally {
			db.execute("UPDATE settlement.commission_liabilities SET outstanding_minor = 500 WHERE ride_id = ?", ride);
			checks.run();
		}
	}

	/** The triggers refuse this; somebody with all rights on the database could still do it. */
	@Test
	void aJournalThatDoesNotBalanceIsReported() {
		UUID ride = fixtures.settled(driver, 500);
		String change = "UPDATE ledger.ledger_postings SET amount_minor = amount_minor + ? WHERE direction = 'CREDIT' "
				+ "AND journal_id = (SELECT id FROM ledger.ledger_journals WHERE business_ref_id = ?)";
		withoutTriggers(change, 1, ride);
		try {
			assertThat(found()).containsExactly(new Finding(Check.JOURNALS_BALANCE, 1, 0),
					new Finding(Check.BALANCES_MATCH_POSTINGS, 1, 0));
		}
		finally {
			withoutTriggers(change, -1, ride);
		}
	}

	private void withoutTriggers(String sql, Object... values) {
		tx.executeWithoutResult(status -> {
			db.execute("SET LOCAL session_replication_role = replica");
			db.execute(sql, values);
		});
	}

	// ------------------------------------------------------------------------------------------------ for finance

	@Test
	void financeRunsTheChecksAndOthersDoNot() throws Exception {
		StaffTokens staff = new StaffTokens(db, tokens);
		StaffTokens.Staff officer = staff.staff("FINANCE_OFFICER");
		String admin = staff.staffToken("PLATFORM_ADMIN");
		mvc.perform(post("/admin/v1/finance/checks/run").header(HttpHeaders.AUTHORIZATION, officer.bearer()))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.lastRun.ok").value(true))
			.andExpect(jsonPath("$.lastRun.at").isNotEmpty())
			.andExpect(jsonPath("$.lastRun.findings.length()").value(0));
		assertThat(db.fetchValue("SELECT count(*) FROM admin.audit_logs WHERE actor_id = ? AND action = 'FINANCE_CHECKS_RUN'",
				officer.id())).isEqualTo(1L);
		for (String token : List.of(admin, officer.bearer(), staff.staffToken("FINANCE_APPROVER"))) {
			mvc.perform(get("/admin/v1/finance/checks").header(HttpHeaders.AUTHORIZATION, token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lastRun.ok").value(true));
		}
		mvc.perform(post("/admin/v1/finance/checks/run").header(HttpHeaders.AUTHORIZATION, admin))
			.andExpect(status().isForbidden());
		mvc.perform(get("/admin/v1/finance/checks").header(HttpHeaders.AUTHORIZATION, staff.staffToken("SUPPORT_AGENT")))
			.andExpect(status().isForbidden());
	}

	@Test
	void theFindingsAreShown() throws Exception {
		fixtures.settled(driver, 500);
		db.execute("UPDATE settlement.driver_cash_positions SET outstanding_minor = 7 WHERE driver_id = ?", driver);
		checks.run();
		mvc.perform(get("/admin/v1/finance/checks").header(HttpHeaders.AUTHORIZATION,
				new StaffTokens(db, tokens).staffToken("FINANCE_OFFICER")))
			.andExpect(jsonPath("$.lastRun.ok").value(false))
			.andExpect(jsonPath("$.lastRun.findings[0].check").value("POSITIONS_MATCH_LIABILITIES"))
			.andExpect(jsonPath("$.lastRun.findings[0].count").value(1))
			.andExpect(jsonPath("$.lastRun.findings[0].repaired").value(1));
	}

	@Test
	void bothJobsAreScheduled() throws Exception {
		CronTrigger nightly = (CronTrigger) scheduler.getTrigger(TriggerKey.triggerKey("finance-checks", "settlement"));
		assertThat(nightly.getCronExpression()).isEqualTo("0 30 2 ? * *");
		assertThat(nightly.getTimeZone().getID()).isEqualTo("Africa/Addis_Ababa");
		assertThat(scheduler.checkExists(JobKey.jobKey("cash-position-upkeep", "settlement"))).isTrue();
	}

}
