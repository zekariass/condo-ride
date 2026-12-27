package com.condoride.api.reward.application;

import java.nio.charset.StandardCharsets;

import com.condoride.api.IntegrationTest;
import com.condoride.api.Traces;
import com.condoride.api.identity.application.AccountClosures;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.reward.application.RewardFixtures.Person;
import com.condoride.api.reward.application.RewardFixtures.Rider;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.reward.application.RewardFixtures.input;
import static com.condoride.api.reward.application.RewardFixtures.money;
import static com.condoride.api.reward.application.RewardFixtures.read;
import static com.condoride.api.reward.application.RewardFixtures.referral;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ride credit ends with the account, also in the books (technical design §20.3). */
@IntegrationTest
class LeavingWithCreditTests {

	private static final String DELETION = "/v1/me/deletion-request";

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
	Ledger ledger;

	@Autowired
	AccountClosures closures;

	private RewardFixtures rewards;

	private Person driver;

	private Person hana;

	@BeforeEach
	void setUp() throws Exception {
		rewards = new RewardFixtures(mvc, db, tokens, tx, listener);
		driver = rewards.driver();
		hana = rewards.passenger();
	}

	@AfterEach
	void end() {
		rewards.endAll();
	}

	@Test
	void creditIsLostAndThePersonIsToldBefore() throws Exception {
		rewards.running(input("CASHBACK", 100_000, "\"amount\":" + money(1_000)));
		rewards.completed(driver.id(), new Rider(hana));
		rewards.call(hana.bearer(), "GET", DELETION, null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.open").isEmpty())
			.andExpect(jsonPath("$.creditLost.amountMinor").value(1_000));
		db.execute("UPDATE identity.users SET preferred_language = 'en' WHERE id = ?", hana.id());
		assertThat(rewards.call(hana.bearer(), "POST", "/v1/me/data-export", null)
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8))
			.contains("<h2>Ride credit</h2>", "Cashback", "ETB 10.00");

		rewards.call(hana.bearer(), "POST", DELETION, null).andExpect(status().isOk());
		assertThat(rewards.credits(hana.id())).containsExactly("CASHBACK 1000 ACTIVE");
		erase(hana);
		assertThat(rewards.credits(hana.id())).containsExactly("CASHBACK 1000 EXPIRED");
		assertThat(ledger.balance(LedgerAccount.PASSENGER_PROMOTIONAL_BALANCE, hana.id()).amountMinor()).isZero();
	}

	@Test
	void aFriendGetsTheRewardAlsoIfWhoInvitedThemIsGone() throws Exception {
		rewards.running(referral(1, 3_000, 2_000, 100_000));
		String code = read(rewards.call(hana.bearer(), "GET", "/v1/wallet", null), "$.invitation.code");
		Person friend = rewards.passenger();
		rewards.call(friend.bearer(), "POST", "/v1/referrals", "{\"code\":\"" + code + "\"}")
			.andExpect(status().is2xxSuccessful());
		rewards.call(hana.bearer(), "POST", DELETION, null).andExpect(status().isOk());
		erase(hana);

		rewards.completed(driver.id(), new Rider(friend));
		assertThat(rewards.credits(friend.id())).containsExactly("WAS_INVITED 2000 ACTIVE");
		assertThat(rewards.credits(hana.id())).isEmpty();
		rewards.call(rewards.passenger().bearer(), "POST", "/v1/referrals", "{\"code\":\"" + code + "\"}")
			.andExpect(status().is4xxClientError());
	}

	private void erase(Person person) {
		Traces.due(db, person.id());
		closures.eraseDue();
		assertThat(db.fetchValue("SELECT status FROM identity.users WHERE id = ?", person.id())).isEqualTo("PSEUDONYMISED");
	}

}
