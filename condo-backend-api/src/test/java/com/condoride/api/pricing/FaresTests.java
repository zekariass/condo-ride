package com.condoride.api.pricing;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.condoride.api.IntegrationTest;
import com.condoride.api.StaffTokens;
import com.condoride.api.geo.application.CommunityService;
import com.condoride.api.geo.application.PlaceService;
import com.condoride.api.geo.application.RouteService;
import com.condoride.api.geo.application.RouteViews.Location;
import com.condoride.api.geo.application.RouteViews.RouteDetail;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.pricing.application.Actor;
import com.condoride.api.pricing.application.CommissionRules;
import com.condoride.api.pricing.application.DistanceRules;
import com.condoride.api.pricing.application.FareTables;
import com.condoride.api.pricing.application.Fares;
import com.condoride.api.pricing.application.Fares.Line;
import com.condoride.api.pricing.application.Fares.Price;
import com.condoride.api.pricing.application.Fares.Quote;
import com.condoride.api.pricing.application.Fares.Section;
import com.condoride.api.pricing.application.PricingCommands.CommissionRuleInput;
import com.condoride.api.pricing.application.PricingCommands.DistanceRuleInput;
import com.condoride.api.pricing.application.PricingCommands.FareTableEntryInput;
import com.condoride.api.pricing.application.PricingCommands.FareTableInput;
import com.condoride.api.pricing.application.PricingCommands.ScopeType;
import com.condoride.api.pricing.application.PricingViews.FareTable;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** {@link Fares} against the database: which rule applies when, competing approvals, and quotes that never change. */
@IntegrationTest
class FaresTests {

	@Autowired
	Fares fares;

	@Autowired
	FareTables fareTables;

	@Autowired
	DistanceRules distanceRules;

	@Autowired
	CommissionRules commissionRules;

	@Autowired
	CommunityService communities;

	@Autowired
	PlaceService places;

	@Autowired
	RouteService routes;

	@Autowired
	DSLContext db;

	@Autowired
	AccessTokens tokens;

	PricingFixture fixture;

	Actor officer;

	Actor approver;

	RouteDetail route;

	String category;

	@BeforeEach
	void setUp() {
		fixture = new PricingFixture(communities, places, routes, db);
		officer = Actor.officer(new StaffTokens(db, tokens).staff("FINANCE_OFFICER").id());
		approver = Actor.approver(new StaffTokens(db, tokens).staff("FINANCE_APPROVER").id());
		route = fixture.route();
		category = fixture.category();
	}

	@AfterEach
	void hideCategories() {
		fixture.hideCategories();
	}

	@Test
	void anEntryWinsOverTheDistanceRuleAndCommissionIsOnTheDriversFare() {
		commission(ScopeType.ROUTE, route.id().toString(), 1250, 0);
		distanceRule();
		UUID table = table(12_300, null).id();

		Price fixed = fares.price(section(0, 3, soon()), 3);
		assertThat(fixed.farePerSeat()).isEqualTo(Money.etb(12_300));
		assertThat(fixed.total()).isEqualTo(Money.etb(36_900));
		assertThat(fixed.payable()).isEqualTo(Money.etb(36_900));
		assertThat(fixed.platformDiscount()).isEqualTo(Money.etb(0));
		assertThat(fixed.tax()).isEqualTo(Money.etb(0));
		// 12.5 % of 369.00 = 46.125 → half-up to the santim, once, on the total
		assertThat(fixed.commission()).isEqualTo(Money.etb(4613));
		assertThat(fixed.fareTableId()).isEqualTo(table);
		assertThat(fixed.lines()).containsExactly(new Line("FIXED_FARE", Money.etb(12_300)));

		Price byDistance = fares.price(section(0, 1, soon()), 1);
		assertThat(byDistance.fareTableId()).isNull();
		assertThat(byDistance.lines()).extracting(Line::code).startsWith("BASE", "DISTANCE", "TIME");
		assertThat(sum(byDistance)).isEqualTo(byDistance.farePerSeat());

		assertThat(fares.priceAll(List.of(section(0, 1, soon()), section(0, 3, soon())), 1))
			.extracting(Price::farePerSeat)
			.containsExactly(byDistance.farePerSeat(), Money.etb(12_300));
	}

	@Test
	void theMostSpecificCommissionAppliesAndNeverExceedsTheFare() {
		table(12_000, null);
		commission(ScopeType.CATEGORY, category, 500, 0);
		assertThat(fares.price(section(0, 3, soon()), 1).commission()).isEqualTo(Money.etb(600));
		UUID byRoute = commission(ScopeType.ROUTE, route.id().toString(), 1000, 250);
		Price price = fares.price(section(0, 3, soon()), 2);
		assertThat(price.commission()).isEqualTo(Money.etb(2650));
		assertThat(price.commissionRuleId()).isEqualTo(byRoute);
		assertThat(price.commissionRateBps()).isEqualTo(1000);
		commission(ScopeType.ROUTE, route.id().toString(), 10_000, 250);
		assertThat(fares.price(section(0, 3, soon()), 1).commission()).isEqualTo(Money.etb(12_000));
	}

	@Test
	void withoutAFareOrACommissionNothingIsPriced() {
		commission(ScopeType.ROUTE, route.id().toString(), 1000, 0);
		assertNotAvailable(section(0, 3, soon()));
		table(12_000, null);
		assertThat(fares.price(section(0, 3, soon()), 1).total()).isEqualTo(Money.etb(12_000));
		assertNotAvailable(section(0, 1, soon()));
		// Before any rule existed.
		assertNotAvailable(section(0, 3, Instant.parse("2020-01-01T00:00:00Z")));

		// A fare alone is not enough: in 2019 there was no commission rule of any scope.
		db.execute("""
				INSERT INTO pricing.distance_fare_rules (id, vehicle_category_code, base_minor, per_km_minor, per_min_minor,
				  min_fare_minor, max_fare_minor, version, status, effective_from, effective_to, approved_at)
				VALUES (gen_random_uuid(), ?, 1000, 100, 10, 1000, 9000, 99, 'RETIRED', '2019-01-01', '2020-01-01', now())""",
				category);
		assertNotAvailable(section(0, 3, Instant.parse("2019-06-01T00:00:00Z")));
	}

	@Test
	void theChangeOverIsExactToTheMicrosecond() {
		commission(ScopeType.ROUTE, route.id().toString(), 1000, 0);
		table(10_000, null);
		Instant start = Instant.now().plus(Duration.ofDays(3)).truncatedTo(ChronoUnit.SECONDS);
		FareTable second = table(12_000, start);
		assertThat(second.effectiveFrom()).isEqualTo(start);

		assertThat(fareAt(start.minusNanos(1000))).isEqualTo(10_000);
		// Finer than the database stores: still before the change, never rounded into it.
		assertThat(fareAt(start.minusNanos(1))).isEqualTo(10_000);
		assertThat(fareAt(start)).isEqualTo(12_000);
		assertThat(fareAt(start.plusNanos(1000))).isEqualTo(12_000);

		// Sections of one call may be picked up on both sides of the change.
		assertThat(fares.priceAll(List.of(section(0, 3, start.minusSeconds(1)), section(0, 3, start)), 1))
			.extracting(price -> price.farePerSeat().amountMinor())
			.containsExactly(10_000L, 12_000L);

		// One without a fare (no entry for this pair, no distance rule) does not fail the others, and the order stays.
		assertThat(fares.priceAvailable(
				List.of(section(0, 3, start), section(0, 1, start), section(0, 3, start.minusSeconds(1))), 1))
			.extracting(price -> price.map(found -> found.farePerSeat().amountMinor()).orElse(null))
			.containsExactly(12_000L, null, 10_000L);

		// Replacing the scheduled version before it starts: it never takes effect.
		table(13_000, start);
		assertThat(fareAt(start.minusNanos(1000))).isEqualTo(10_000);
		assertThat(fareAt(start)).isEqualTo(13_000);
		assertThat(fareTables.get(second.id()).status().name()).isEqualTo("RETIRED");
		assertContinuous();
	}

	@Test
	void anApprovalNeverReachesIntoThePast() {
		commission(ScopeType.ROUTE, route.id().toString(), 1000, 0);
		table(10_000, null);
		Instant before = Instant.now();
		FareTable late = table(12_000, before.minus(Duration.ofDays(30)));
		assertThat(late.effectiveFrom()).isAfterOrEqualTo(before.truncatedTo(ChronoUnit.MICROS));
		assertThat(fareAt(late.effectiveFrom().minusNanos(1000))).isEqualTo(10_000);
		assertThat(fareAt(late.effectiveFrom())).isEqualTo(12_000);
	}

	@Test
	void competingApprovalsLeaveExactlyOneRuleInEffect() throws Exception {
		commission(ScopeType.ROUTE, route.id().toString(), 1000, 0);
		table(10_000, null);
		Instant start = Instant.now().plus(Duration.ofDays(2)).truncatedTo(ChronoUnit.SECONDS);
		for (int round = 0; round < 5; round++) {
			List<UUID> pending = new ArrayList<>();
			for (int i = 0; i < 8; i++) {
				// Some start at once, some at the same later instant, some in between.
				pending.add(submitted(11_000 + 100 * i, switch (i % 3) {
					case 0 -> null;
					case 1 -> start;
					default -> start.minusSeconds(3600L * i);
				}));
			}
			assertThat(approveTogether(pending)).containsOnly("OK");
			assertContinuous();
			assertThat(inEffect(Instant.now())).isEqualTo(1);
			assertThat(inEffect(start)).isEqualTo(1);
			assertThat(fareAt(start)).isPositive();
		}
	}

	@Test
	void approvingOneVersionTwiceAtOnceWorksOnce() throws Exception {
		UUID id = submitted(10_000, null);
		assertThat(approveTogether(List.of(id, id, id, id))).containsExactlyInAnyOrder("OK", "INVALID_STATE",
				"INVALID_STATE", "INVALID_STATE");
		assertThat(db.fetchValue("SELECT count(*) FROM admin.audit_logs WHERE target_id = ? AND action LIKE '%APPROVED'",
				id.toString())).isEqualTo(1L);
	}

	@Test
	void theDatabaseItselfRefusesOverlapsAndSelfApproval() {
		table(10_000, null);
		UUID second = submitted(11_000, null);
		assertThatThrownBy(() -> db.execute("""
				UPDATE pricing.fare_tables SET status = 'ACTIVE', approved_at = now(), effective_from = now() + interval '1 hour'
				WHERE id = ?""", second)).isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> db.execute("UPDATE pricing.fare_tables SET approved_by = ? WHERE id = ?",
				officer.staffId(), second))
			.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void aDirectionalRuleShowsAsALineAndEndsOnTime() {
		commission(ScopeType.ROUTE, route.id().toString(), 1000, 0);
		table(12_000, null);
		db.execute("""
				INSERT INTO pricing.directional_pricing_rules (id, route_id, direction_type, adjustment_bps, status, effective_from,
				  effective_to)
				VALUES (gen_random_uuid(), ?, 'RETURN', -1500, 'ACTIVE', '2030-01-01T00:00:00Z', '2030-02-01T00:00:00Z')""",
				route.id());
		Instant end = Instant.parse("2030-02-01T00:00:00Z");
		Price price = fares.price(section(0, 3, end.minusSeconds(1)), 2);
		assertThat(price.farePerSeat()).isEqualTo(Money.etb(10_200));
		assertThat(price.commission()).isEqualTo(Money.etb(2040));
		assertThat(price.lines()).containsExactly(new Line("FIXED_FARE", Money.etb(12_000)),
				new Line("DIRECTIONAL", Money.etb(-1800)));
		assertThat(fareAt(end)).isEqualTo(12_000);
	}

	@Test
	void aQuoteKeepsItsPriceWhateverHappensToTheRules() {
		commission(ScopeType.ROUTE, route.id().toString(), 1000, 0);
		distanceRule();
		table(12_000, null);
		UUID passenger = fixture.passenger();
		UUID ride = UUID.randomUUID();
		Instant pickup = soon().plusNanos(1);
		Instant before = Instant.now();
		Quote fixed = fares.quote(passenger, ride, section(0, 3, pickup), 2);
		Quote byDistance = fares.quote(passenger, ride, section(0, 1, pickup), 1);
		assertThat(Duration.between(before, fixed.expiresAt())).isBetween(Duration.ofMinutes(10).minusMillis(1),
				Duration.ofMinutes(10).plusSeconds(30));

		table(20_000, null);
		commission(ScopeType.ROUTE, route.id().toString(), 3000, 0);

		assertThat(fares.price(section(0, 3, pickup), 2).total()).isEqualTo(Money.etb(40_000));
		assertThat(fares.findQuote(fixed.id())).contains(fixed);
		assertThat(fares.findQuote(byDistance.id())).contains(byDistance);
		assertThat(fixed.price().total()).isEqualTo(Money.etb(24_000));
		assertThat(fixed.price().commission()).isEqualTo(Money.etb(2400));
		assertThat(db.fetchValue("SELECT fare_rule_ref->>'fareTableVersion' FROM pricing.fare_quotes WHERE id = ?",
				fixed.id())).isEqualTo("1");

		// Expired quotes are still returned; the caller decides.
		db.execute("UPDATE pricing.fare_quotes SET created_at = now() - interval '2 hours', expires_at = now() - interval '1 hour' WHERE id = ?",
				fixed.id());
		assertThat(fares.findQuote(fixed.id())).hasValueSatisfying(q -> assertThat(q.expiresAt()).isBefore(Instant.now()));
		assertThat(fares.findQuote(UUID.randomUUID())).isEmpty();
	}

	private List<String> approveTogether(List<UUID> ids) throws Exception {
		CountDownLatch go = new CountDownLatch(1);
		try (var threads = Executors.newFixedThreadPool(ids.size())) {
			List<Future<String>> running = ids.stream().map(id -> threads.submit(() -> {
				go.await();
				try {
					fareTables.approve(approver, id);
					return "OK";
				}
				catch (ApiException ex) {
					return ex.code().name();
				}
			})).toList();
			go.countDown();
			List<String> results = new ArrayList<>();
			for (Future<String> result : running) {
				results.add(result.get());
			}
			return results;
		}
	}

	/** The approved periods of the scope, without the empty ones, follow each other and the last one is open. */
	private void assertContinuous() {
		var rows = db.fetch("""
				SELECT effective_to IS NOT DISTINCT FROM lead(effective_from) OVER (ORDER BY effective_from) AS joined
				FROM pricing.fare_tables
				WHERE route_id = ? AND status IN ('ACTIVE', 'RETIRED') AND effective_to IS DISTINCT FROM effective_from""",
				route.id());
		assertThat(rows).isNotEmpty();
		assertThat(rows.getValues("joined", Boolean.class)).containsOnly(true);
	}

	private long inEffect(Instant at) {
		return fareTables.list(route.id(), category, null)
			.stream()
			.filter(table -> List.of("ACTIVE", "RETIRED").contains(table.status().name()))
			.filter(table -> !table.effectiveFrom().isAfter(at)
					&& (table.effectiveTo() == null || table.effectiveTo().isAfter(at)))
			.count();
	}

	private void assertNotAvailable(Section section) {
		assertThatThrownBy(() -> fares.price(section, 1)).isInstanceOfSatisfying(ApiException.class,
				ex -> assertThat(ex.code()).isEqualTo(ErrorCode.FARE_NOT_AVAILABLE));
	}

	private long fareAt(Instant pickup) {
		return fares.price(section(0, 3, pickup), 1).farePerSeat().amountMinor();
	}

	private static Money sum(Price price) {
		return price.lines().stream().map(Line::amount).reduce(Money.etb(0), Money::plus);
	}

	private static Instant soon() {
		return Instant.now().plusSeconds(60);
	}

	private Section section(int from, int to, Instant pickupAt) {
		Location a = route.locations().get(from);
		Location b = route.locations().get(to);
		return new Section(route.id(), "RETURN", route.originCommunityId(), category, a.placeId(), b.placeId(),
				b.offsetM() - a.offsetM(), b.typicalOffsetS() - a.typicalOffsetS(), pickupAt);
	}

	/** Submitted fare table with one entry, for the full route. */
	private UUID submitted(long fare, Instant effectiveFrom) {
		UUID id = fareTables.create(officer, new FareTableInput(route.id(), category, effectiveFrom, null, null,
				List.of(new FareTableEntryInput(route.locations().getFirst().placeId(),
						route.locations().getLast().placeId(), Money.etb(fare)))))
			.id();
		fareTables.submit(officer, id);
		return id;
	}

	private FareTable table(long fare, Instant effectiveFrom) {
		return fareTables.approve(approver, submitted(fare, effectiveFrom));
	}

	private void distanceRule() {
		UUID id = distanceRules.create(officer, new DistanceRuleInput(category, Money.etb(2000), Money.etb(533),
				Money.etb(47), Money.etb(3000), Money.etb(25_000), null, null, null)).id();
		distanceRules.submit(officer, id);
		distanceRules.approve(approver, id);
	}

	private UUID commission(ScopeType type, String ref, int bps, long fixed) {
		UUID id = commissionRules
			.create(officer, new CommissionRuleInput(type, ref, bps, Money.etb(fixed), null, null))
			.id();
		commissionRules.submit(officer, id);
		commissionRules.approve(approver, id);
		return id;
	}

}
