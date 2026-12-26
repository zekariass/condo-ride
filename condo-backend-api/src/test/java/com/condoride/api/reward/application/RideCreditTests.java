package com.condoride.api.reward.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.reward.application.RewardFixtures.Person;
import com.condoride.api.reward.application.RewardFixtures.Rider;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.reward.application.RewardFixtures.input;
import static com.condoride.api.reward.application.RewardFixtures.money;
import static com.condoride.api.reward.application.RewardFixtures.referral;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cashback and invitations: credited exactly once, never money (AC-17 as far as rides are paid in cash). */
@IntegrationTest
class RideCreditTests {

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

	@Autowired
	Ledger ledger;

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

	private long balance(Person person) {
		return ledger.balance(LedgerAccount.PASSENGER_PROMOTIONAL_BALANCE, person.id()).amountMinor();
	}

	private ResultActions wallet(Person person) throws Exception {
		return rewards.call(person.bearer(), "GET", "/v1/wallet", null);
	}

	private String code(Person person) throws Exception {
		return RewardFixtures.read(wallet(person), "$.invitation.code");
	}

	private ResultActions enter(Person person, String code) throws Exception {
		return rewards.call(person.bearer(), "POST", "/v1/referrals", "{\"code\":\"" + code + "\"}");
	}

	private static String cashback(String... terms) {
		return input("CASHBACK", 100_000, terms);
	}

	// ------------------------------------------------------------------------------------------------ cashback

	@Test
	void aPaidRideGivesCreditOnceFromOneCampaign() throws Exception {
		UUID campaign = rewards
			.running(cashback("\"percent\":10", "\"maxAmount\":" + money(1_500), "\"validDays\":90"));
		rewards.running(cashback("\"amount\":" + money(9_000)));
		Person two = rewards.passenger();
		Person unpaid = rewards.passenger();
		UUID ride = rewards.ride(driver.id(), new Rider(hana), new Rider(two.id(), 2, true),
				new Rider(unpaid.id(), 1, false), new Rider(driver.id(), 1, true));
		rewards.deliver(new RideCompleted(UUID.randomUUID(), ride, driver.id(), Instant.now()));
		rewards.deliver(new RideCompleted(UUID.randomUUID(), ride, driver.id(), Instant.now()));

		assertThat(rewards.credits(hana.id())).containsExactly("CASHBACK 1000 ACTIVE");
		// 10 % of 200 would be 20.
		assertThat(rewards.credits(two.id())).containsExactly("CASHBACK 1500 ACTIVE");
		assertThat(rewards.credits(unpaid.id())).isEmpty();
		assertThat(rewards.credits(driver.id())).isEmpty();
		assertThat(rewards.state(campaign)).isEqualTo("ACTIVE 25 of 1000");
		assertThat(balance(hana)).isEqualTo(1_000);
		assertThat(rewards.messages(hana.id())).containsExactly("CREDIT_FOR_RIDE");
		wallet(hana).andExpect(status().isOk())
			.andExpect(jsonPath("$.balance.amountMinor").value(1_000))
			.andExpect(jsonPath("$.usable").value(false))
			.andExpect(jsonPath("$.offers.length()").value(2))
			.andExpect(jsonPath("$.offers[0].percent").value(10))
			.andExpect(jsonPath("$.invitation").doesNotExist())
			.andExpect(jsonPath("$.canEnterCode").value(false))
			.andExpect(jsonPath("$.history[0].type").value("CASHBACK"))
			.andExpect(jsonPath("$.history[0].expiresAt").isNotEmpty());
	}

	@Test
	void nobodyGetsMoreThanTheLimitPerPerson() throws Exception {
		rewards.running(cashback("\"amount\":" + money(1_000), "\"perPersonCap\":" + money(2_500)));
		for (int i = 0; i < 4; i++) {
			rewards.completed(driver.id(), new Rider(hana));
		}
		assertThat(rewards.credits(hana.id())).containsExactly("CASHBACK 1000 ACTIVE", "CASHBACK 1000 ACTIVE",
				"CASHBACK 500 ACTIVE");
	}

	@Test
	void unusedCreditExpiresOrIsTakenBack() throws Exception {
		UUID campaign = rewards.running(cashback("\"amount\":" + money(1_000), "\"validDays\":30"));
		rewards.completed(driver.id(), new Rider(hana));
		db.execute("UPDATE reward.credits SET expires_at = now() WHERE user_id = ?", hana.id());
		upkeep.run();
		upkeep.run();
		rewards.completed(driver.id(), new Rider(hana));
		assertThat(rewards.credits(hana.id())).containsExactly("CASHBACK 1000 EXPIRED", "CASHBACK 1000 ACTIVE");
		UUID credit = db
			.resultQuery("SELECT id FROM reward.credits WHERE user_id = ? AND status = 'ACTIVE'", hana.id())
			.fetchOne(0, UUID.class);
		rewards.approve(RewardFixtures.requested(rewards.admin(rewards.officer(), "POST",
				"/given/" + credit + "/take-back-requests", "{\"reason\":\"The ride did not happen\"}")))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.target.label").value("Hana Bekele"));
		assertThat(balance(hana)).isZero();
		assertThat(rewards.state(campaign)).isEqualTo("ACTIVE 0 of 1000");
		wallet(hana).andExpect(jsonPath("$.history[*].type")
			.value(org.hamcrest.Matchers.contains("TAKEN_BACK", "CASHBACK", "EXPIRED", "CASHBACK")));
	}

	// ------------------------------------------------------------------------------------------------ invitations

	@Test
	void bothGetCreditAfterEnoughPaidRidesOfTheFriend() throws Exception {
		UUID campaign = rewards.running(referral(2, 3_000, 2_000, 100_000));
		String code = code(hana);
		assertThat(code).matches("CONDO-[2-9A-HJKMNP-Z]{5}").isEqualTo(code(hana));
		Person friend = rewards.passenger();
		wallet(friend).andExpect(jsonPath("$.canEnterCode").value(true))
			.andExpect(jsonPath("$.enteredCode").doesNotExist());
		enter(friend, code.toLowerCase().replace("-", " ")).andExpect(status().isOk())
			.andExpect(jsonPath("$.canEnterCode").value(false))
			.andExpect(jsonPath("$.enteredCode.amount.amountMinor").value(2_000))
			.andExpect(jsonPath("$.enteredCode.ridesMade").value(0));

		rewards.completed(driver.id(), new Rider(friend));
		rewards.completed(driver.id(), new Rider(friend.id(), 1, false));
		assertThat(rewards.credits(friend.id())).isEmpty();
		rewards.completed(driver.id(), new Rider(friend));
		rewards.completed(driver.id(), new Rider(friend));
		assertThat(rewards.credits(friend.id())).containsExactly("WAS_INVITED 2000 ACTIVE");
		assertThat(rewards.credits(hana.id())).containsExactly("INVITED_SOMEBODY 3000 ACTIVE");
		assertThat(rewards.state(campaign)).isEqualTo("ACTIVE 50 of 1000");
		wallet(hana).andExpect(jsonPath("$.invitation.invited").value(1))
			.andExpect(jsonPath("$.invitation.rewarded").value(1));
		wallet(friend).andExpect(jsonPath("$.enteredCode.rewarded").value(true));
	}

	@Test
	void aCodeIsOnlyForNewPeopleWhoWereReallyInvited() throws Exception {
		Person friend = rewards.passenger();
		enter(friend, "CONDO-23456").andExpect(status().isConflict());
		rewards.running(referral(1, 3_000, 2_000, 100_000));
		String code = code(hana);
		enter(friend, "CONDO-23456").andExpect(status().isNotFound());
		enter(hana, code).andExpect(status().isConflict());
		// One phone.
		Person sameDevice = rewards.passenger();
		for (Person person : new Person[] { hana, sameDevice }) {
			db.execute("INSERT INTO identity.refresh_tokens (id, user_id, family_id, token_hash, device_id, expires_at) "
					+ "VALUES (?, ?, gen_random_uuid(), ?, 'phone-of-hana', now() + interval '1 day')", UUID.randomUUID(), person.id(),
					person.id().toString());
		}
		enter(sameDevice, code).andExpect(status().isConflict());
		// Has travelled, although without paying.
		Person known = rewards.passenger();
		rewards.completed(driver.id(), new Rider(known.id(), 1, false));
		enter(known, code).andExpect(status().isConflict());
		Person old = rewards.passenger();
		db.execute("UPDATE identity.users SET created_at = now() - interval '31 days' WHERE id = ?", old.id());
		enter(old, code).andExpect(status().isConflict());

		enter(friend, code).andExpect(status().isOk());
		enter(friend, code).andExpect(status().isConflict());
		// Not back again.
		enter(hana, code(friend)).andExpect(status().isConflict());
	}

	@Test
	void ridesWithTheInviterAtTheWheelDoNotCount() throws Exception {
		rewards.running(referral(1, 3_000, 2_000, 100_000));
		Person friend = rewards.passenger();
		enter(friend, code(driver)).andExpect(status().isOk());
		rewards.completed(driver.id(), new Rider(friend));
		assertThat(rewards.credits(friend.id())).isEmpty();
		rewards.completed(rewards.driver().id(), new Rider(friend));
		assertThat(rewards.credits(friend.id())).containsExactly("WAS_INVITED 2000 ACTIVE");
	}

	@Test
	void anAcceptedInvitationIsHonouredAfterTheCampaignAndTheInviterHasALimit() throws Exception {
		UUID campaign = rewards.running(referral(1, 3_000, 2_000, 100_000, "\"perPersonCap\":" + money(4_000)));
		String code = code(hana);
		Person one = rewards.passenger();
		Person two = rewards.passenger();
		Person three = rewards.passenger();
		for (Person friend : new Person[] { one, two, three }) {
			enter(friend, code).andExpect(status().isOk());
		}
		rewards.admin(rewards.officer(), "POST", "/programmes/" + campaign + "/end", "{\"reason\":\"Enough\"}")
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.programme.status").value("ENDED"));
		enter(rewards.passenger(), code).andExpect(status().isConflict());
		rewards.completed(driver.id(), new Rider(one), new Rider(two), new Rider(three));
		assertThat(rewards.credits(hana.id())).containsExactlyInAnyOrder("INVITED_SOMEBODY 3000 ACTIVE",
				"INVITED_SOMEBODY 1000 ACTIVE");
		assertThat(rewards.credits(three.id())).containsExactly("WAS_INVITED 2000 ACTIVE");
		assertThat(rewards.state(campaign)).isEqualTo("ENDED 100 of 1000");
	}

	@Test
	void codesCannotBeTriedOutForever() throws Exception {
		rewards.running(referral(1, 3_000, 2_000, 100_000));
		for (int i = 0; i < 10; i++) {
			enter(hana, "CONDO-2222" + (i % 8 + 2)).andExpect(status().isNotFound());
		}
		enter(hana, "CONDO-22222").andExpect(status().isTooManyRequests());
	}

}
