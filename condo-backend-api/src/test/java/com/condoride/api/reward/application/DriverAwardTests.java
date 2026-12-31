package com.condoride.api.reward.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.booking.application.RideSettlement.Carried;
import com.condoride.api.booking.application.RideSettlement.CompletedRide;
import com.condoride.api.booking.application.RideSettlement.Paid;
import com.condoride.api.booking.application.RideSettlement.Settled;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.reward.application.RewardFixtures.Person;
import com.condoride.api.reward.application.RewardFixtures.Rider;
import com.condoride.api.ride.application.RideEvents.RideCompleted;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.settlement.application.CheckViews.Check;
import com.condoride.api.settlement.application.CheckViews.Finding;
import com.condoride.api.settlement.application.FinanceChecks;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.reward.application.RewardFixtures.cash;
import static com.condoride.api.reward.application.RewardFixtures.journeys;
import static com.condoride.api.reward.application.RewardFixtures.money;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What drivers earn with completed rides, exactly once and never over the budget (AC-16). States show birr, everything else santim. */
@IntegrationTest
class DriverAwardTests {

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
	RideSettlement settlement;

	@Autowired
	RewardUpkeep upkeep;

	@Autowired
	FinanceChecks checks;

	@Autowired
	Ledger ledger;

	private RewardFixtures rewards;

	private Person driver;

	@BeforeEach
	void setUp() throws Exception {
		rewards = new RewardFixtures(mvc, db, tokens, tx, listener);
		driver = rewards.driver();
	}

	@AfterEach
	void end() {
		rewards.endAll();
	}

	private long balance(LedgerAccount account) {
		return ledger.balance(account, driver.id()).amountMinor();
	}

	/** Settles a completed cash ride with this commission. */
	private Settled settled(long commission) {
		return settled(rewards.ride(driver.id()), commission);
	}

	private Settled settled(UUID ride, long commission) {
		return tx.execute(status -> settlement.settle(new CompletedRide(ride, driver.id(), Instant.now(), 4, List
			.of(new Carried(UUID.randomUUID(), 1, Paid.CASH, Money.etb(commission * 10), Money.etb(0),
					Money.etb(commission))))));
	}

	/** Without the check of unsettled rides: the copies of {@link RewardFixtures} are completed without a settlement. */
	private List<Finding> findings() {
		return checks.run().lastRun().findings().stream().filter(it -> it.check() != Check.RIDES_SETTLED).toList();
	}

	/** The checks repair what other tests left behind; from the second time on they find the same again and again. */
	private List<Finding> settledFindings() {
		findings();
		return findings();
	}

	// ------------------------------------------------------------------------------------------------ counting

	@Test
	void theGoalIsRewardedOnce() throws Exception {
		UUID programme = rewards.running(cash(30_000, 3, 100_000));
		rewards.completed(driver.id(), 2);
		assertThat(rewards.awards(driver.id())).isEmpty();
		UUID third = rewards.ride(driver.id(), new Rider(rewards.passenger()));
		RideCompleted event = new RideCompleted(UUID.randomUUID(), third, driver.id(), Instant.now());
		rewards.deliver(event);
		// The same event again, and another one about the same ride.
		rewards.deliver(event);
		rewards.deliver(new RideCompleted(UUID.randomUUID(), third, driver.id(), Instant.now()));
		rewards.completed(driver.id(), 3);

		assertThat(rewards.awards(driver.id())).containsExactly("PAID 300");
		assertThat(rewards.state(programme)).isEqualTo("ACTIVE 300 of 1000");
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isEqualTo(30_000);
		assertThat(rewards.messages(driver.id())).containsExactly("REWARD_MONEY");
		rewards.call(driver.bearer(), "GET", "/v1/driver/rewards", null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.programmes[0].value").value(6))
			.andExpect(jsonPath("$.programmes[0].threshold").value(3))
			.andExpect(jsonPath("$.programmes[0].reached").value(true))
			.andExpect(jsonPath("$.programmes[0].waiting").value(false))
			.andExpect(jsonPath("$.programmes[0].reward.amount.amountMinor").value(30_000))
			.andExpect(jsonPath("$.awards.length()").value(1))
			.andExpect(jsonPath("$.awards[0].status").value("PAID"));
	}

	@Test
	void onlyRidesWithinTheTermsCount() throws Exception {
		UUID other = rewards.rides.route().id();
		rewards.running(cash(10_000, 1, 100_000, "\"minRiders\":2"));
		rewards.running(cash(11_000, 1, 100_000, "\"routeIds\":[\"" + other + "\"]"));
		rewards.running(cash(12_000, 1, 100_000, "\"vehicleCategories\":[\"MINIBUS\"]"));
		rewards.running(cash(13_000, 1, 100_000, "\"startsOn\":\"" + RewardFixtures.today().plusDays(1) + "\""));
		UUID draft = rewards.draft(cash(14_000, 1, 100_000));
		Rider payer = new Rider(rewards.passenger());
		Rider nonPayer = new Rider(rewards.passenger().id(), 3, false);
		rewards.completed(driver.id());
		rewards.completed(driver.id(), nonPayer);
		rewards.completed(driver.id(), payer, nonPayer);
		assertThat(rewards.awards(driver.id())).isEmpty();
		assertThat(rewards.state(draft)).isEqualTo("DRAFT 0 of 1000");
		// Two people in one booking are two riders.
		rewards.completed(driver.id(), new Rider(rewards.passenger().id(), 2, true));
		assertThat(rewards.awards(driver.id())).containsExactly("PAID 100");
	}

	@Test
	void ridesBeforeTheStartDoNotCount() throws Exception {
		rewards.running(cash(10_000, 1, 100_000));
		UUID before = rewards.ride(driver.id(), Instant.now().minus(1, ChronoUnit.MINUTES), 0,
				new Rider(rewards.passenger()));
		rewards.deliver(new RideCompleted(UUID.randomUUID(), before, driver.id(), Instant.now()));
		assertThat(rewards.awards(driver.id())).isEmpty();
	}

	@Test
	void punctualRidesAndTravellersAreCountedAsWell() throws Exception {
		rewards.running(cash(10_000, 2, 100_000, "\"metric\":\"ON_TIME_RIDES\""));
		rewards.running(cash(20_000, 5, 100_000, "\"metric\":\"OCCUPIED_SEATS\""));
		Instant now = Instant.now().plusSeconds(5);
		UUID late = rewards.ride(driver.id(), now, 30, new Rider(rewards.passenger().id(), 3, true));
		rewards.deliver(new RideCompleted(UUID.randomUUID(), late, driver.id(), now));
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).isEmpty();
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).containsExactlyInAnyOrder("PAID 100", "PAID 200");
	}

	@Test
	void someProgrammesAreOnlyForPeakHours() throws Exception {
		rewards.running(cash(10_000, 1, 100_000, "\"peakOnly\":true"));
		db.execute("UPDATE geo.routes SET own_peak_hours = true WHERE id = ?", rewards.routeId());
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).isEmpty();
		db.execute("INSERT INTO geo.route_peak_windows (route_id, weekday, starts_at, ends_at) "
				+ "SELECT ?, day, '00:00', '23:59:59.999999' FROM generate_series(1, 7) day", rewards.routeId());
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).containsExactly("PAID 100");
	}

	/** Every week, month or once; a week starts on Monday in Addis Ababa. */
	@Test
	void everyPeriodHasItsOwnGoal() throws Exception {
		UUID weekly = rewards.running(cash(10_000, 1, 100_000, "\"period\":\"WEEKLY\"",
				"\"startsOn\":\"" + RewardFixtures.today().minusDays(30) + "\""));
		db.execute("UPDATE reward.programmes SET activated_at = now() - interval '30 days' WHERE id = ?", weekly);
		rewards.completed(driver.id(), 2);
		Instant lastWeek = Instant.now().minus(7, ChronoUnit.DAYS);
		UUID earlier = rewards.ride(driver.id(), lastWeek, 0, new Rider(rewards.passenger()));
		rewards.deliver(new RideCompleted(UUID.randomUUID(), earlier, driver.id(), lastWeek));
		assertThat(rewards.awards(driver.id())).containsExactly("PAID 100", "PAID 100");
		rewards.call(driver.bearer(), "GET", "/v1/driver/rewards", null)
			.andExpect(jsonPath("$.programmes.length()").value(1))
			.andExpect(jsonPath("$.programmes[0].value").value(2));
	}

	@Test
	void ofProgrammesThatStandAloneOnlyTheFirstCounts() throws Exception {
		rewards.running(cash(10_000, 1, 100_000, "\"stackable\":false"));
		rewards.running(cash(20_000, 1, 100_000, "\"stackable\":false"));
		rewards.running(cash(30_000, 1, 100_000));
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).containsExactlyInAnyOrder("PAID 100", "PAID 300");
	}

	// ------------------------------------------------------------------------------------------------ budget

	@Test
	void whenTheBudgetIsUsedUpDriversWaitForMore() throws Exception {
		UUID programme = rewards.running(cash(30_000, 1, 50_000));
		rewards.completed(rewards.driver().id(), 1);
		assertThat(rewards.state(programme)).isEqualTo("ACTIVE 300 of 500");
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).isEmpty();
		assertThat(rewards.state(programme)).isEqualTo("PAUSED! 300 of 500");
		rewards.call(driver.bearer(), "GET", "/v1/driver/rewards", null)
			.andExpect(jsonPath("$.programmes[0].waiting").value(true));
		rewards.admin(rewards.officer(), "GET", "/programmes/" + programme, null)
			.andExpect(jsonPath("$.waitingForBudget").value(1))
			.andExpect(jsonPath("$.programme.outOfBudget").value(true));
		rewards.admin(rewards.officer(), "POST", "/programmes/" + programme + "/resume", "{\"reason\":\"Go on\"}")
			.andExpect(status().isConflict());

		rewards.raiseBudget(programme, 90_000);
		// The event that the programme goes on is delivered on another thread.
		for (int i = 0; i < 100 && rewards.awards(driver.id()).isEmpty(); i++) {
			Thread.sleep(50);
		}
		assertThat(rewards.awards(driver.id())).containsExactly("PAID 300");
		assertThat(rewards.state(programme)).isEqualTo("ACTIVE 600 of 900");
	}

	@Test
	void driversWhoReachTheGoalTogetherShareTheBudget() throws Exception {
		UUID programme = rewards.running(cash(30_000, 1, 95_000));
		List<Person> drivers = List.of(rewards.driver(), rewards.driver(), rewards.driver(), rewards.driver(), driver);
		List<RideCompleted> events = drivers.stream()
			.map(each -> new RideCompleted(UUID.randomUUID(), rewards.ride(each.id(), new Rider(rewards.passenger())),
					each.id(), Instant.now()))
			.toList();
		RideFixtures.together(events.stream().<Callable<Void>>map(event -> () -> {
			rewards.deliver(event);
			return null;
		}).toList());
		assertThat(drivers.stream().mapToInt(each -> rewards.awards(each.id()).size()).sum()).isEqualTo(3);
		assertThat(rewards.state(programme)).isEqualTo("PAUSED! 900 of 950");
	}

	// ------------------------------------------------------------------------------------------------ free journeys

	@Test
	void aFreeJourneyTakesTheCommissionOffOneWholeRide() throws Exception {
		List<Finding> before = settledFindings();
		UUID programme = rewards.running(journeys(2, 6_000, 1, 100_000));
		rewards.completed(driver.id(), 1);
		assertThat(rewards.awards(driver.id())).containsExactly("ACTIVE 2/2");
		// Set aside: 2 x 60.
		assertThat(rewards.state(programme)).isEqualTo("ACTIVE 120 of 1000");
		assertThat(rewards.messages(driver.id())).containsExactly("REWARD_FREE_JOURNEYS");

		Settled small = settled(4_000);
		assertThat(small.waived()).isEqualTo(Money.etb(4_000));
		assertThat(small.totalOwed()).isEqualTo(Money.etb(0));
		assertThat(small.standing().unsettledRides()).isZero();
		assertThat(rewards.state(programme)).isEqualTo("ACTIVE 100 of 1000");

		// More than the programme pays for: the rest is owed.
		Settled large = settled(10_000);
		assertThat(large.waived()).isEqualTo(Money.etb(6_000));
		assertThat(large.owedForThisRide()).isEqualTo(Money.etb(4_000));
		assertThat(rewards.awards(driver.id())).containsExactly("USED 0/2");
		assertThat(rewards.state(programme)).isEqualTo("ACTIVE 100 of 1000");

		assertThat(settled(5_000).waived()).isEqualTo(Money.etb(0));
		assertThat(balance(LedgerAccount.DRIVER_COMMISSION_RECEIVABLE)).isEqualTo(9_000);
		// Waived commission is no revenue, and the nightly checks agree.
		assertThat(findings()).isEqualTo(before);
		rewards.call(driver.bearer(), "GET", "/v1/driver/earnings?period=DAY", null)
			.andExpect(jsonPath("$.commission.amountMinor").value(9_000));
	}

	@Test
	void theJourneysThatEndFirstAreUsedFirstAndTheRestExpires() throws Exception {
		UUID longer = rewards.running(journeys(1, 5_000, 1, 100_000, "\"validDays\":60"));
		UUID shorter = rewards.running(journeys(2, 3_000, 1, 100_000, "\"validDays\":10"));
		rewards.completed(driver.id(), 1);
		assertThat(settled(9_000).waived()).isEqualTo(Money.etb(3_000));
		assertThat(rewards.state(shorter)).isEqualTo("ACTIVE 60 of 1000");
		db.execute("UPDATE reward.driver_awards SET expires_at = now() WHERE programme_id = ?", shorter);
		assertThat(settled(9_000).waived()).isEqualTo(Money.etb(5_000));
		upkeep.run();
		upkeep.run();
		assertThat(rewards.awards(driver.id())).containsExactlyInAnyOrder("EXPIRED 1/2", "USED 0/1");
		assertThat(rewards.state(shorter)).isEqualTo("ACTIVE 30 of 1000");
		assertThat(rewards.state(longer)).isEqualTo("ACTIVE 50 of 1000");
	}

	// ------------------------------------------------------------------------------------------------ paying and taking back

	@Test
	void aRewardPaysCommissionWhenTheDriverWantsIt() throws Exception {
		List<Finding> before = settledFindings();
		rewards.running(cash(30_000, 1, 100_000));
		String pay = "/v1/driver/wallet/pay-from-earnings";
		rewards.call(driver.bearer(), "POST", pay, null)
			.andExpect(status().isConflict())
			.andExpect(jsonPath("$.code").value("INVALID_STATE"));
		settled(20_000);
		settled(25_000);
		rewards.completed(driver.id(), 1);
		rewards.call(driver.bearer(), "POST", pay, null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.commissionOwed.amountMinor").value(15_000))
			.andExpect(jsonPath("$.earningsBalance.amountMinor").value(0))
			.andExpect(jsonPath("$.cashEligibility.unsettledRides").value(1));
		rewards.call(driver.bearer(), "GET", "/v1/driver/wallet/transactions", null)
			.andExpect(jsonPath("$.items[*].type")
				.value(org.hamcrest.Matchers.contains("FROM_EARNINGS", "REWARD", "COMMISSION", "COMMISSION")));
		assertThat(findings()).isEqualTo(before);
	}

	@Test
	void whatWasGivenByMistakeIsTakenBackByTwoPeopleUnlessItWasUsed() throws Exception {
		UUID money = rewards.running(cash(30_000, 1, 100_000));
		UUID free = rewards.running(journeys(3, 6_000, 1, 100_000));
		rewards.completed(driver.id(), 1);
		settled(6_000);
		UUID cashAward = award(money);
		UUID freeAward = award(free);
		String first = RewardFixtures.requested(takeBack(cashAward));
		String second = RewardFixtures.requested(takeBack(freeAward));
		rewards.admin(rewards.officer(), "GET", "/programmes/" + money + "/given", null)
			.andExpect(jsonPath("$.items[0].takeBackRequested").value(true))
			.andExpect(jsonPath("$.items[0].person").value("Abel Tesfaye"));
		rewards.approve(first)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.target.label").value("Abel Tesfaye"))
			.andExpect(jsonPath("$.details.amount.amountMinor").value(30_000))
			.andExpect(jsonPath("$.details.programmeId").value(money.toString()));
		rewards.approve(second).andExpect(status().isOk()).andExpect(jsonPath("$.details.journeys").value(2));
		assertThat(rewards.awards(driver.id())).containsExactlyInAnyOrder("TAKEN_BACK 300", "TAKEN_BACK 2/3");
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isZero();
		assertThat(rewards.state(money)).isEqualTo("ACTIVE 0 of 1000");
		assertThat(rewards.state(free)).isEqualTo("ACTIVE 60 of 1000");
		assertThat(settled(6_000).waived()).isEqualTo(Money.etb(0));
		takeBack(cashAward).andExpect(status().isConflict());
		rewards.call(driver.bearer(), "GET", "/v1/driver/wallet/transactions", null)
			.andExpect(jsonPath("$.items[?(@.type == 'REWARD_TAKEN_BACK')].amount.amountMinor").value(30_000));

		// Somebody else has already paid commission with it.
		driver = rewards.driver();
		settled(10_000);
		rewards.completed(driver.id(), 1);
		rewards.call(driver.bearer(), "POST", "/v1/driver/wallet/pay-from-earnings", null).andExpect(status().isOk());
		rewards.approve(RewardFixtures.requested(takeBack(award(money)))).andExpect(status().isConflict());
		assertThat(balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE)).isEqualTo(20_000);
	}

	private UUID award(UUID programme) {
		return db.resultQuery("SELECT id FROM reward.driver_awards WHERE programme_id = ? AND driver_id = ?", programme,
				driver.id()).fetchOne(0, UUID.class);
	}

	private org.springframework.test.web.servlet.ResultActions takeBack(UUID id) throws Exception {
		return rewards.admin(rewards.officer(), "POST", "/given/" + id + "/take-back-requests",
				"{\"reason\":\"Rides without passengers\"}");
	}

	@Test
	void programmesForOtherVehiclesAreNotShown() throws Exception {
		rewards.running(cash(10_000, 5, 100_000, "\"vehicleCategories\":[\"MINIBUS\"]"));
		UUID mine = rewards.running(cash(10_000, 5, 100_000, "\"vehicleCategories\":[\"CAR\"]", "\"amount\":" + money(7_000)));
		rewards.call(driver.bearer(), "GET", "/v1/driver/rewards", null)
			.andExpect(jsonPath("$.programmes.length()").value(1))
			.andExpect(jsonPath("$.programmes[0].id").value(mine.toString()))
			.andExpect(jsonPath("$.programmes[0].value").value(0));
		rewards.call(rewards.passenger().bearer(), "GET", "/v1/driver/rewards", null).andExpect(status().isForbidden());
	}

}
