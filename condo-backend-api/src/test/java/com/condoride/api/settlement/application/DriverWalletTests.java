package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.booking.application.RideRoutes;
import com.condoride.api.booking.application.RideSettlement;
import com.condoride.api.booking.application.RideSettlement.Paid;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.ride.application.RideFixtures;
import com.condoride.api.ride.application.RideFixtures.Driver;
import com.condoride.api.settlement.application.WalletViews.EarningsPeriod;
import com.condoride.api.settlement.infrastructure.EarningsStore;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.jayway.jsonpath.JsonPath;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionTemplate;

import static com.condoride.api.settlement.application.SettlementFixtures.carried;
import static com.condoride.api.settlement.application.SettlementFixtures.completed;
import static com.condoride.api.settlement.application.SettlementFixtures.decision;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What drivers see of their money (API specification §3.9). */
@IntegrationTest
class DriverWalletTests {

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
	DriverAccounts accounts;

	@Autowired
	CashPositions positions;

	@Autowired
	LiabilityStore liabilities;

	@Autowired
	EarningsStore earnings;

	@Autowired
	DriverStatements statements;

	@Autowired
	Ledger ledger;

	@Autowired
	RideRoutes routes;

	@Autowired
	SettlementProperties properties;

	private SettlementFixtures fixtures;

	private Driver driver;

	@BeforeEach
	void setUp() throws Exception {
		fixtures = new SettlementFixtures(mvc, db, tokens, tx, settlement);
		driver = fixtures.driver();
	}

	private ResultActions read(String path) throws Exception {
		return mvc.perform(get("/v1/driver" + path).header(HttpHeaders.AUTHORIZATION, driver.bearer()));
	}

	private void act(Runnable change) {
		tx.executeWithoutResult(status -> change.run());
	}

	/** Every page. */
	private List<String> all(String path, String member) throws Exception {
		List<String> items = new ArrayList<>();
		String cursor = null;
		do {
			String body = RideFixtures.body(read(path + (path.contains("?") ? "&" : "?") + "limit=2"
					+ (cursor == null ? "" : "&cursor=" + cursor)).andExpect(status().isOk()));
			List<Object> page = JsonPath.read(body, "$.items[*]." + member);
			assertThat(page.size()).isBetween(1, 2);
			page.forEach(item -> items.add(item.toString()));
			cursor = JsonPath.<java.util.Map<String, Object>>read(body, "$").get("nextCursor") instanceof String next ? next
					: null;
		}
		while (cursor != null);
		return items;
	}

	@Test
	void aNewDriverOwesNothing() throws Exception {
		read("/wallet").andExpect(status().isOk())
			.andExpect(jsonPath("$.commissionOwed.amountMinor").value(0))
			.andExpect(jsonPath("$.prepaidBalance.amountMinor").value(0))
			.andExpect(jsonPath("$.earningsBalance.amountMinor").value(0))
			.andExpect(jsonPath("$.cashEligibility.eligible").value(true))
			.andExpect(jsonPath("$.cashEligibility.warning").value(false))
			.andExpect(jsonPath("$.cashEligibility.maxRides").value(10))
			.andExpect(jsonPath("$.cashEligibility.maxOutstanding.amountMinor").value(100_000))
			.andExpect(jsonPath("$.payTo.length()").value(0))
			.andExpect(jsonPath("$.oldestOwedSince").doesNotExist());
		read("/liabilities").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
		read("/wallet/transactions").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
	}

	@Test
	void walletLiabilitiesAndTransactionsTellTheSameStory() throws Exception {
		List<UUID> rides = new ArrayList<>();
		for (long commission : List.of(100, 200, 300, 400, 500)) {
			rides.add(fixtures.settled(driver.id(), commission));
		}
		fixtures.settled(fixtures.driver().id(), 9_999);
		act(() -> accounts.settleManually(decision(), driver.id(), Money.etb(350)));

		read("/wallet").andExpect(jsonPath("$.commissionOwed.amountMinor").value(1_150))
			.andExpect(jsonPath("$.cashEligibility.unsettledRides").value(3))
			.andExpect(jsonPath("$.oldestOwedSince").value(db.resultQuery(
					"SELECT created_at FROM settlement.commission_liabilities WHERE ride_id = ?", rides.get(2))
				.fetchOne(0, Instant.class)
				.toString()));
		assertThat(all("/liabilities", "rideId"))
			.containsExactlyElementsOf(rides.subList(2, 5).stream().map(UUID::toString).toList());
		assertThat(all("/liabilities?status=CLOSED", "rideId")).containsExactly(rides.get(1).toString(),
				rides.get(0).toString());
		read("/liabilities").andExpect(jsonPath("$.items[0].status").value("PARTIALLY_SETTLED"))
			.andExpect(jsonPath("$.items[0].amount.amountMinor").value(300))
			.andExpect(jsonPath("$.items[0].outstanding.amountMinor").value(250))
			.andExpect(jsonPath("$.items[0].cashFares.amountMinor").value(3_000))
			.andExpect(jsonPath("$.items[0].route.code").isNotEmpty())
			.andExpect(jsonPath("$.items[0].completedAt").isNotEmpty());

		act(() -> accounts.reverse(decision(), fixtures.liability(rides.get(4))));
		act(() -> accounts.writeOff(decision(), fixtures.liability(rides.get(3))));
		act(() -> accounts.settleManually(decision(), driver.id(), Money.etb(1_000)));
		fixtures.settled(driver.id(), 50);
		assertThat(all("/wallet/transactions", "type")).containsExactly("FROM_PREPAID", "COMMISSION", "TO_PREPAID",
				"PAYMENT", "WRITE_OFF", "CORRECTION", "PAYMENT", "COMMISSION", "COMMISSION", "COMMISSION", "COMMISSION",
				"COMMISSION");
		assertThat(all("/wallet/transactions", "amount.amountMinor")).containsExactly("50", "50", "750", "250", "400",
				"500", "350", "500", "400", "300", "200", "100");
		read("/wallet").andExpect(jsonPath("$.commissionOwed.amountMinor").value(0))
			.andExpect(jsonPath("$.prepaidBalance.amountMinor").value(700));
		read("/wallet/transactions?limit=2").andExpect(jsonPath("$.items[1].rideId").isNotEmpty())
			.andExpect(jsonPath("$.items[1].routeCode").isNotEmpty());
	}

	/** Technical design §20.3. */
	@Test
	void nobodyLeavesWithADebtOrWithoutTheirMoney() throws Exception {
		fixtures.settled(driver.id(), 500);
		leave().andExpect(status().isConflict()).andExpect(jsonPath("$.open", contains("COMMISSION_OWED")));
		act(() -> accounts.settleManually(decision(), driver.id(), Money.etb(800)));
		leave().andExpect(status().isConflict()).andExpect(jsonPath("$.open", contains("MONEY_HELD")));
		db.execute("UPDATE identity.users SET preferred_language = 'en' WHERE id = ?", driver.id());
		assertThat(RideFixtures.body(mvc.perform(post("/v1/me/data-export").header(HttpHeaders.AUTHORIZATION, driver.bearer()))
			.andExpect(status().isOk()))).contains("<h2>Fares and commission</h2>", "<td>ETB 50.00</td>",
					"Added to the prepaid balance", "<td>ETB 3.00</td>");
		fixtures.settled(driver.id(), 300);
		leave().andExpect(status().isOk());
	}

	private ResultActions leave() throws Exception {
		return mvc.perform(post("/v1/me/deletion-request").header(HttpHeaders.AUTHORIZATION, driver.bearer()));
	}

	// ------------------------------------------------------------------------------------------------ earnings

	private void earned(String at, long fare, long commission, int seats) {
		Instant completedAt = Instant.parse(at);
		fixtures.settle(completed(fixtures.ride(driver.id(), completedAt), driver.id(), completedAt,
				carried(Paid.CASH, seats, fare, commission)));
	}

	/** Days start at midnight in Addis Ababa, which is 21:00 UTC. */
	@Test
	void earningsByDayWeekAndMonth() throws Exception {
		// Dates in the past that stay within 13 months whenever this runs: a week from a Monday two months ago.
		LocalDate monday = RideFixtures.today().minusMonths(2).withDayOfMonth(15)
			.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY));
		earned(monday.minusDays(1) + "T20:59:59Z", 5_000, 500, 1);
		earned(monday.minusDays(1) + "T21:00:00Z", 10_000, 1_000, 3);
		earned(monday + "T20:59:59Z", 10_000, 1_000, 2);
		earned(monday.plusDays(6) + "T12:00:00Z", 20_000, 2_000, 2);

		read("/earnings?period=WEEK&date=" + monday.plusDays(3)).andExpect(status().isOk())
			.andExpect(jsonPath("$.from").value(monday.toString()))
			.andExpect(jsonPath("$.to").value(monday.plusDays(6).toString()))
			.andExpect(jsonPath("$.net.amountMinor").value(36_000))
			.andExpect(jsonPath("$.previousNet.amountMinor").value(4_500))
			.andExpect(jsonPath("$.fares.amountMinor").value(40_000))
			.andExpect(jsonPath("$.cashFares.amountMinor").value(40_000))
			.andExpect(jsonPath("$.digitalFares.amountMinor").value(0))
			.andExpect(jsonPath("$.commission.amountMinor").value(4_000))
			.andExpect(jsonPath("$.trips").value(3))
			.andExpect(jsonPath("$.riders").value(7))
			// 7 of 12
			.andExpect(jsonPath("$.seatFillPercent").value(58))
			.andExpect(jsonPath("$.days.length()").value(7))
			.andExpect(jsonPath("$.days[0].net.amountMinor").value(18_000))
			.andExpect(jsonPath("$.days[0].trips").value(2))
			.andExpect(jsonPath("$.days[1].net.amountMinor").value(0))
			.andExpect(jsonPath("$.days[6].trips").value(1));
		read("/earnings?period=DAY&date=" + monday).andExpect(jsonPath("$.net.amountMinor").value(18_000))
			.andExpect(jsonPath("$.previousNet.amountMinor").value(4_500))
			.andExpect(jsonPath("$.days.length()").value(1));
		read("/earnings?period=MONTH&date=" + monday)
			.andExpect(jsonPath("$.from").value(monday.withDayOfMonth(1).toString()))
			.andExpect(jsonPath("$.days.length()").value(monday.lengthOfMonth()));
	}

	private long previousNet(String now, EarningsPeriod period, String date) {
		DriverWallets wallets = new DriverWallets(positions, liabilities, earnings, statements, ledger, routes, properties,
				Clock.fixed(Instant.parse(now), ZoneOffset.UTC));
		return wallets.earnings(driver.id(), period, LocalDate.parse(date)).previousNet().amountMinor();
	}

	/** 5 October 2026 is a Monday. Each day of the week before has an amount of its own. */
	@Test
	void aRunningWeekIsComparedWithTheSameDaysOfTheLastOne() {
		for (int i = 0; i < 7; i++) {
			earned(LocalDate.parse("2026-09-28").plusDays(i) + "T09:00:00Z", 1L << i, 0, 1);
		}
		// 23:59 on Wednesday in Addis Ababa, then midnight: Thursday, although it is still Wednesday in UTC.
		assertThat(previousNet("2026-10-07T20:59:59Z", EarningsPeriod.WEEK, "2026-10-05")).isEqualTo(0b111);
		assertThat(previousNet("2026-10-07T21:00:00Z", EarningsPeriod.WEEK, "2026-10-05")).isEqualTo(0b1111);
		assertThat(previousNet("2026-10-04T21:00:00Z", EarningsPeriod.WEEK, "2026-10-05")).isEqualTo(0b1);
		// Sunday, and afterwards.
		assertThat(previousNet("2026-10-11T09:00:00Z", EarningsPeriod.WEEK, "2026-10-05")).isEqualTo(0b1111111);
		assertThat(previousNet("2026-10-11T21:00:00Z", EarningsPeriod.WEEK, "2026-10-05")).isEqualTo(0b1111111);
		// Yesterday as a whole, also early in the morning.
		assertThat(previousNet("2026-09-30T01:00:00Z", EarningsPeriod.DAY, "2026-09-30")).isEqualTo(0b10);
	}

	@Test
	void aRunningMonthIsComparedWithTheSameDaysOfTheLastOne() {
		earned("2026-01-31T21:00:00Z", 1, 0, 1);
		earned("2026-02-12T20:59:59Z", 10, 0, 1);
		earned("2026-02-12T21:00:00Z", 100, 0, 1);
		earned("2026-02-28T09:00:00Z", 1_000, 0, 1);
		earned("2026-02-28T21:00:00Z", 10_000, 0, 1);
		assertThat(previousNet("2026-03-12T09:00:00Z", EarningsPeriod.MONTH, "2026-03-01")).isEqualTo(11);
		assertThat(previousNet("2026-03-12T21:00:00Z", EarningsPeriod.MONTH, "2026-03-01")).isEqualTo(111);
		// February has no 31st, and March does not count for itself.
		assertThat(previousNet("2026-03-31T09:00:00Z", EarningsPeriod.MONTH, "2026-03-31")).isEqualTo(1_111);
		assertThat(previousNet("2026-05-02T09:00:00Z", EarningsPeriod.MONTH, "2026-03-05")).isEqualTo(1_111);
	}

	@Test
	void earningsWithoutTripsAndReversedCommission() throws Exception {
		read("/earnings?period=DAY").andExpect(status().isOk())
			.andExpect(jsonPath("$.from").value(RideFixtures.today().toString()))
			.andExpect(jsonPath("$.net.amountMinor").value(0))
			.andExpect(jsonPath("$.seatFillPercent").doesNotExist())
			.andExpect(jsonPath("$.days.length()").value(1));
		UUID ride = fixtures.settled(driver.id(), 100);
		read("/earnings?period=DAY").andExpect(jsonPath("$.net.amountMinor").value(900));
		act(() -> accounts.reverse(decision(), fixtures.liability(ride)));
		read("/earnings?period=DAY").andExpect(jsonPath("$.net.amountMinor").value(1_000))
			.andExpect(jsonPath("$.commission.amountMinor").value(0));
	}

	@Test
	void earningsAreNotForTheFutureOrLongAgo() throws Exception {
		LocalDate today = RideFixtures.today();
		for (String query : List.of("period=DAY&date=" + today.plusDays(1),
				"period=DAY&date=" + today.minusMonths(13).minusDays(1))) {
			read("/earnings?" + query).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.errors[0].field").value("date"));
		}
		for (String query : List.of("period=YEAR", "period=DAY&date=yesterday", "")) {
			read("/earnings?" + query).andExpect(status().isBadRequest());
		}
		read("/earnings?period=MONTH&date=" + today.minusMonths(13)).andExpect(status().isOk());
	}

	@Test
	void onlyForDriversAndWithAValidCursor() throws Exception {
		String passenger = "Bearer " + tokens.issueForUser(driver.id(), List.of("PASSENGER")).value();
		for (String path : List.of("/wallet", "/liabilities", "/wallet/transactions", "/earnings?period=DAY")) {
			mvc.perform(get("/v1/driver" + path).header(HttpHeaders.AUTHORIZATION, passenger))
				.andExpect(status().isForbidden());
			mvc.perform(get("/v1/driver" + path)).andExpect(status().isUnauthorized());
		}
		for (String path : List.of("/liabilities?cursor=nonsense", "/wallet/transactions?cursor=nonsense")) {
			read(path).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
		}
		read("/liabilities?status=SOME").andExpect(status().isBadRequest());
	}

}
