package com.condoride.api.settlement.application.finance;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens.Staff;
import com.condoride.api.settlement.application.finance.FinanceFixture.Debtor;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;

import static com.condoride.api.settlement.application.finance.FinanceFixture.body;
import static com.condoride.api.settlement.application.finance.FinanceFixture.limits;
import static com.condoride.api.settlement.application.finance.FinanceFixture.reason;
import static com.condoride.api.settlement.application.finance.FinanceFixture.requested;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What the console shows about drivers' commission, and to whom. */
@IntegrationTest
class FinanceReadTests {

	@Autowired
	FinanceFixture finance;

	Staff officer;

	Staff approver;

	@BeforeEach
	void setUp() {
		officer = finance.staff("FINANCE_OFFICER");
		approver = finance.staff("FINANCE_APPROVER");
	}

	/** Gives the driver a name that no other test uses, to find them among everybody else's drivers. */
	private void rename(Debtor debtor, String lastName) {
		finance.db.execute("UPDATE driver.driver_profiles SET last_name = ? WHERE user_id = ?", lastName, debtor.id());
	}

	private static String unique() {
		return "Zed" + UUID.randomUUID().toString().replaceAll("[^a-f]", "") + UUID.randomUUID().toString().substring(0, 6);
	}

	@Test
	void driversAreListedByWhatTheyOwe() throws Exception {
		String name = unique();
		Debtor ok = finance.owing(1000);
		Debtor near = finance.owing(80_000);
		Debtor restricted = finance.owing(100_000);
		Debtor paid = finance.owing(2000);
		for (Debtor debtor : List.of(ok, near, restricted, paid)) {
			rename(debtor, name);
		}
		finance.approve(approver, finance.settlementRequest(officer, paid, 2500)).andExpect(status().isOk());

		list(name, "").andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(restricted, near, ok, paid))))
			.andExpect(jsonPath("$.items[*].state").value(contains("RESTRICTED", "NEAR_LIMIT", "OK", "OK")))
			.andExpect(jsonPath("$.items[0].driver.name").value("Abel " + name))
			.andExpect(jsonPath("$.items[0].unsettledRides").value(1))
			.andExpect(jsonPath("$.items[0].outstanding.amountMinor").value(100_000))
			.andExpect(jsonPath("$.items[0].maxOutstanding.amountMinor").value(100_000))
			.andExpect(jsonPath("$.items[0].oldestOwedSince").exists())
			.andExpect(jsonPath("$.items[3].oldestOwedSince").doesNotExist())
			.andExpect(jsonPath("$.items[3].prepaid.amountMinor").value(500));
		list(name, "&status=OWING").andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(restricted, near, ok))));
		list(name, "&status=NEAR_LIMIT").andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(near))));
		list(name, "&status=RESTRICTED").andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(restricted))));

		String page = body(list(name, "&limit=3").andExpect(jsonPath("$.items").value(hasSize(3))));
		list(name, "&limit=3&cursor=" + JsonPath.read(page, "$.nextCursor"))
			.andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(paid))))
			.andExpect(jsonPath("$.nextCursor").doesNotExist());
		list(name, "&cursor=nonsense").andExpect(status().isBadRequest());
	}

	@Test
	void driversWithLimitsOfTheirOwnCanBeListed() throws Exception {
		String name = unique();
		Debtor own = finance.owing(1000);
		Debtor back = finance.owing(2000);
		Debtor general = finance.owing(3000);
		for (Debtor debtor : List.of(own, back, general)) {
			rename(debtor, name);
		}
		for (Debtor debtor : List.of(own, back)) {
			finance
				.approve(approver, requested(finance.call(officer, "POST", debtor.path() + "/limits", limits(5, 50_000))))
				.andExpect(status().isOk());
		}
		finance
			.approve(approver, requested(finance.call(officer, "POST", back.path() + "/limits",
					"{\"useGeneral\":true,\"reason\":\"Agreed with operations\"}")))
			.andExpect(status().isOk());

		list(name, "").andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(general, back, own))))
			.andExpect(jsonPath("$.items[*].ownLimits").value(contains(false, false, true)));
		list(name, "&status=OWN_LIMITS").andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(own))));
	}

	private org.springframework.test.web.servlet.ResultActions list(String query, String more) throws Exception {
		return finance.call(officer, "GET", "/cash-positions?query=" + query + more, null);
	}

	private static String[] ids(Debtor... debtors) {
		return List.of(debtors).stream().map(debtor -> debtor.id().toString()).toArray(String[]::new);
	}

	@Test
	void driversAreFoundByTheEndOfTheirPhoneNumberWhichIsNeverShown() throws Exception {
		Debtor debtor = finance.owing(1000);
		String phone = finance.db.fetchValue("SELECT phone_e164 FROM identity.users WHERE id = ?", debtor.id()).toString();

		String found = body(list(phone.substring(phone.length() - 8), "")
			.andExpect(jsonPath("$.items[*].driver.id").value(contains(ids(debtor)))));
		assertThat(found).doesNotContain(phone.substring(4));
		assertThat((String) JsonPath.read(found, "$.items[0].driver.phoneMasked"))
			.endsWith(phone.substring(phone.length() - 2));
		assertThat(body(finance.call(officer, "GET", debtor.path(), null))).doesNotContain(phone.substring(4));
		// Three digits would list strangers; as a name nobody has them.
		list(phone.substring(phone.length() - 3), "").andExpect(jsonPath("$.items").isEmpty());
		list("%25", "").andExpect(jsonPath("$.items").isEmpty());
	}

	@Test
	void aPositionShowsOpenRequestsAndItsHistory() throws Exception {
		Debtor debtor = finance.owing(100_000);
		String limits = requested(finance.call(officer, "POST", debtor.path() + "/limits", limits(20, 200_000)));
		finance.approve(approver, limits).andExpect(status().isOk());
		String writeOff = requested(finance.call(officer, "POST", "/liabilities/" + finance.liability(debtor, 0) + "/write-off",
				reason("The driver has left")));
		String settlement = finance.settlementRequest(officer, debtor, 5000);

		finance.call(approver, "GET", debtor.path(), null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.driver.name").value("Abel Tesfaye"))
			.andExpect(jsonPath("$.ownLimits").value(true))
			.andExpect(jsonPath("$.pending[*].id").value(contains(writeOff, settlement)))
			.andExpect(jsonPath("$.pending[0].mine").value(false))
			.andExpect(jsonPath("$.history[*].eligible").value(contains(true, false)))
			.andExpect(jsonPath("$.history[0].reason").value("LIMITS_CHANGED"))
			.andExpect(jsonPath("$.history[0].by").value("Test Staff"))
			.andExpect(jsonPath("$.history[1].reason").value("RIDE_COMPLETED"))
			.andExpect(jsonPath("$.history[1].by").doesNotExist());
		finance.call(officer, "GET", "/cash-positions/" + UUID.randomUUID(), null).andExpect(status().isNotFound());
	}

	@Test
	void aDriverWithoutCashRidesHasAnEmptyPosition() throws Exception {
		Debtor nothing = finance.owing();
		finance.call(officer, "GET", nothing.path(), null)
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.state").value("OK"))
			.andExpect(jsonPath("$.unsettledRides").value(0))
			.andExpect(jsonPath("$.maxRides").value(10))
			.andExpect(jsonPath("$.outstanding.amountMinor").value(0))
			.andExpect(jsonPath("$.prepaid.amountMinor").value(0))
			.andExpect(jsonPath("$.history").isEmpty());
		finance.call(officer, "GET", nothing.path() + "/liabilities", null).andExpect(jsonPath("$.items").isEmpty());
	}

	@Test
	void commissionIsListedByRide() throws Exception {
		Debtor debtor = finance.owing(1000, 2000, 3000);
		finance.approve(approver, finance.settlementRequest(officer, debtor, 1500)).andExpect(status().isOk());
		String path = debtor.path() + "/liabilities";
		String[] rides = debtor.rides().stream().map(UUID::toString).toArray(String[]::new);

		finance.call(officer, "GET", path + "?status=OPEN", null)
			.andExpect(jsonPath("$.items[*].rideId").value(contains(rides[1], rides[2])))
			.andExpect(jsonPath("$.items[0].status").value("PARTIALLY_SETTLED"))
			.andExpect(jsonPath("$.items[0].amount.amountMinor").value(2000))
			.andExpect(jsonPath("$.items[0].outstanding.amountMinor").value(1500))
			.andExpect(jsonPath("$.items[0].cashFares.amountMinor").value(20_000))
			.andExpect(jsonPath("$.items[0].route.code").isNotEmpty())
			.andExpect(jsonPath("$.items[0].plate").value("3 AA " + debtor.driver().vehicle().toString().substring(0, 8).toUpperCase()))
			.andExpect(jsonPath("$.items[0].completedAt").exists());
		finance.call(officer, "GET", path + "?status=CLOSED", null)
			.andExpect(jsonPath("$.items[*].rideId").value(contains(rides[0])));
		String page = body(finance.call(officer, "GET", path + "?limit=2", null)
			.andExpect(jsonPath("$.items[*].rideId").value(contains(rides[2], rides[1]))));
		finance.call(officer, "GET", path + "?limit=2&cursor=" + JsonPath.read(page, "$.nextCursor"), null)
			.andExpect(jsonPath("$.items[*].rideId").value(contains(rides[0])));
		String open = body(finance.call(officer, "GET", path + "?status=OPEN&limit=1", null));
		finance.call(officer, "GET", path + "?status=OPEN&limit=1&cursor=" + JsonPath.read(open, "$.nextCursor"), null)
			.andExpect(jsonPath("$.items[*].rideId").value(contains(rides[2])));
	}

	@Test
	void theStatementNamesTheTransferOnlyForFinance() throws Exception {
		Debtor debtor = finance.owing(3000);
		String settlement = finance.settlementRequest(officer, debtor, 4000);
		String reference = JsonPath.read(body(finance.approve(approver, settlement)), "$.details.reference");
		String path = debtor.path() + "/transactions";

		String all = body(finance.call(officer, "GET", path, null).andExpect(jsonPath("$.items").value(hasSize(3))));
		Map<String, Integer> amounts = Map.of("COMMISSION", 3000, "PAYMENT", 3000, "TO_PREPAID", 1000);
		amounts.forEach((type, amount) -> assertThat(
				(List<Object>) JsonPath.read(all, "$.items[?(@.type == '" + type + "')].amount.amountMinor"))
			.containsExactly(amount));
		assertThat((String) JsonPath.read(all, "$.items[0].reference")).isEqualTo(reference);
		assertThat((String) JsonPath.read(all, "$.items[0].approvalId")).isEqualTo(settlement);
		assertThat((String) JsonPath.read(all, "$.items[2].type")).isEqualTo("COMMISSION");
		assertThat((String) JsonPath.read(all, "$.items[2].rideId")).isEqualTo(debtor.rides().getFirst().toString());
		assertThat((String) JsonPath.read(all, "$.items[2].routeCode")).isNotBlank();
		String page = body(finance.call(officer, "GET", path + "?limit=2", null));
		finance.call(officer, "GET", path + "?limit=2&cursor=" + JsonPath.read(page, "$.nextCursor"), null)
			.andExpect(jsonPath("$.items[*].type").value(contains("COMMISSION")));

		String operations = body(finance.call(finance.staff("OPERATIONS_MANAGER"), "GET", path, null)
			.andExpect(status().isOk()));
		assertThat(operations).contains("PAYMENT").doesNotContain(reference).doesNotContain(settlement);
	}

	@Test
	void theSummaryAddsEverythingUp() throws Exception {
		String before = body(finance.call(officer, "GET", "/finance/summary", null).andExpect(status().isOk()));
		Debtor debtor = finance.owing(100_000, 1000);
		Debtor reversed = finance.owing(80_000);
		finance.approve(approver, finance.settlementRequest(officer, debtor, 500)).andExpect(status().isOk());
		String middle = body(finance.call(approver, "GET", "/finance/summary", null));
		assertThat(difference(before, middle, "$.outstanding.amountMinor")).isEqualTo(180_500);
		assertThat(difference(before, middle, "$.driversOwing")).isEqualTo(2);
		assertThat(difference(before, middle, "$.driversRestricted")).isEqualTo(1);
		assertThat(difference(before, middle, "$.driversNearLimit")).isEqualTo(1);
		assertThat(difference(before, middle, "$.commissionThisMonth.amountMinor")).isEqualTo(181_000);
		assertThat(difference(before, middle, "$.settledThisMonth.amountMinor")).isEqualTo(500);

		String reversal = requested(finance.call(officer, "POST", "/liabilities/" + finance.liability(reversed, 0) + "/reversal",
				reason("The ride never happened")));
		assertThat(difference(middle, body(finance.call(officer, "GET", "/finance/summary", null)), "$.pendingApprovals"))
			.isEqualTo(1);
		finance.approve(approver, reversal).andExpect(status().isOk());
		String after = body(finance.call(officer, "GET", "/finance/summary", null));
		assertThat(difference(before, after, "$.commissionThisMonth.amountMinor")).isEqualTo(101_000);
		assertThat(difference(before, after, "$.pendingApprovals")).isZero();
	}

	private static long difference(String before, String after, String path) {
		return ((Number) JsonPath.read(after, path)).longValue() - ((Number) JsonPath.read(before, path)).longValue();
	}

	@Test
	void everyRoleSeesAndDoesOnlyItsPart() throws Exception {
		Debtor debtor = finance.owing(3000);
		String id = finance.settlementRequest(officer, debtor, 3000);
		String liability = "/liabilities/" + finance.liability(debtor, 0);
		List<String> positions = List.of("/finance/summary", "/cash-positions", debtor.path(), debtor.path() + "/liabilities",
				debtor.path() + "/transactions");
		List<String> financeOnly = List.of("/cash-limits", "/approvals", "/approvals/" + id,
				"/approvals/" + id + "/evidence");
		Map<String, String> requests = Map.of(debtor.path() + "/settlements",
				FinanceFixture.settlement(3000, FinanceFixture.reference(), UUID.randomUUID()), debtor.path() + "/override",
				reason("Not allowed here"), debtor.path() + "/limits", limits(5, 50_000), "/cash-limits", limits(5, 50_000),
				liability + "/reversal", reason("Not allowed here"), liability + "/write-off", reason("Not allowed here"),
				"/finance/evidence", "{\"contentType\":\"application/pdf\",\"sizeBytes\":10}");

		Staff operations = finance.staff("OPERATIONS_MANAGER");
		Staff platform = finance.staff("PLATFORM_ADMIN");
		for (String path : positions) {
			for (Staff allowed : List.of(officer, approver, operations)) {
				finance.call(allowed, "GET", path, null).andExpect(status().isOk());
			}
			finance.call(platform, "GET", path, null).andExpect(status().isForbidden());
		}
		for (String path : financeOnly) {
			for (Staff allowed : List.of(officer, approver)) {
				finance.call(allowed, "GET", path, null).andExpect(status().isOk());
			}
			for (Staff refused : List.of(operations, platform)) {
				finance.call(refused, "GET", path, null).andExpect(status().isForbidden());
			}
		}
		for (Staff refused : List.of(approver, operations, platform)) {
			for (Map.Entry<String, String> request : requests.entrySet()) {
				finance.call(refused, "POST", request.getKey(), request.getValue()).andExpect(status().isForbidden());
			}
		}
		for (Staff refused : List.of(finance.staff("FINANCE_OFFICER"), operations, platform)) {
			finance.approve(refused, id).andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
			finance.decide(refused, id, "reject").andExpect(status().isForbidden());
		}
		finance.call(operations, "GET", debtor.path(), null).andExpect(jsonPath("$.pending").doesNotExist());
		finance.call(officer, "GET", debtor.path(), null).andExpect(jsonPath("$.pending").value(hasSize(1)));
	}

}
