package com.condoride.api.settlement.application;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

import com.condoride.api.booking.application.DriverRunViews.CashEligibilityView;
import com.condoride.api.booking.application.RideRoutes;
import com.condoride.api.booking.application.RideRoutes.RouteName;
import com.condoride.api.booking.application.RideSettlement.CashStanding;
import com.condoride.api.ledger.application.Ledger;
import com.condoride.api.ledger.application.LedgerAccount;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.settlement.application.DriverStatements.Line;
import com.condoride.api.settlement.application.WalletViews.Earnings;
import com.condoride.api.settlement.application.WalletViews.EarningsDay;
import com.condoride.api.settlement.application.WalletViews.EarningsPeriod;
import com.condoride.api.settlement.application.WalletViews.Liability;
import com.condoride.api.settlement.application.WalletViews.LiabilityRoute;
import com.condoride.api.settlement.application.WalletViews.LiabilityScope;
import com.condoride.api.settlement.application.WalletViews.PayTo;
import com.condoride.api.settlement.application.WalletViews.Transaction;
import com.condoride.api.settlement.application.WalletViews.Wallet;
import com.condoride.api.settlement.infrastructure.EarningsStore;
import com.condoride.api.settlement.infrastructure.EarningsStore.Day;
import com.condoride.api.settlement.infrastructure.LiabilityStore;
import com.condoride.api.settlement.infrastructure.LiabilityStore.Owing;
import com.condoride.api.settlement.infrastructure.LiabilityStore.Position;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** A driver's own money, read only. */
@Service
public class DriverWallets {

	static final int EARLIEST_MONTHS = 13;

	private final CashPositions positions;

	private final LiabilityStore liabilities;

	private final EarningsStore earnings;

	private final DriverStatements statements;

	private final Ledger ledger;

	private final RideRoutes routes;

	private final SettlementProperties properties;

	private final Clock clock;

	DriverWallets(CashPositions positions, LiabilityStore liabilities, EarningsStore earnings,
			DriverStatements statements, Ledger ledger, RideRoutes routes, SettlementProperties properties, Clock clock) {
		this.positions = positions;
		this.liabilities = liabilities;
		this.earnings = earnings;
		this.statements = statements;
		this.ledger = ledger;
		this.routes = routes;
		this.properties = properties;
		this.clock = clock;
	}

	/** From one snapshot, so that the amounts belong together while rides end and payments arrive. */
	@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
	public Wallet wallet(UUID driverId) {
		CashStanding standing = positions.standing(driverId);
		return new Wallet(standing.outstanding(), ledger.balance(LedgerAccount.DRIVER_PREPAID_BALANCE, driverId),
				ledger.balance(LedgerAccount.DRIVER_EARNINGS_PAYABLE, driverId), CashEligibilityView.of(standing),
				properties.payTo()
					.stream()
					.map(to -> new PayTo(to.bankEn(), to.bankAm(), to.accountName(), to.accountNumber()))
					.toList(),
				liabilities.oldestOpen(driverId).orElse(null));
	}

	/** Open: oldest first, which is the order in which they are paid. Closed: newest first. */
	public CursorPage<Liability> liabilities(UUID driverId, LiabilityScope scope, String cursor, Integer limit) {
		int size = Cursors.limit(limit);
		List<Owing> rows = liabilities.page(driverId, scope == LiabilityScope.OPEN, position(cursor), size + 1);
		List<Owing> items = rows.subList(0, Math.min(size, rows.size()));
		Map<UUID, RouteName> names = routes.of(items.stream().map(Owing::rideId).collect(Collectors.toSet()));
		List<Liability> page = items.stream().map(row -> liability(row, names.get(row.rideId()))).toList();
		return rows.size() <= size ? CursorPage.last(page) : new CursorPage<>(page,
				Cursors.encode(items.getLast().createdAt().toString(), items.getLast().id().toString()));
	}

	private static Liability liability(Owing row, RouteName route) {
		return new Liability(row.id(), row.rideId(), new LiabilityRoute(route.code(), route.nameEn(), route.nameAm()),
				row.completedAt(), Money.etb(row.cashFaresMinor()), Money.etb(row.amountMinor()),
				Money.etb(row.outstandingMinor()), LiabilityStatus.valueOf(row.status()));
	}

	private static Position position(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new Position(Instant.parse(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (DateTimeException | IllegalArgumentException ex) {
			throw new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
		}
	}

	/** Newest first. */
	public CursorPage<Transaction> transactions(UUID driverId, String cursor, Integer limit) {
		CursorPage<Line> lines = statements.page(driverId, cursor, limit);
		Map<UUID, RouteName> names = routes.of(lines.items()
			.stream()
			.map(Line::rideId)
			.filter(rideId -> rideId != null)
			.collect(Collectors.toSet()));
		return new CursorPage<>(lines.items()
			.stream()
			.map(line -> new Transaction(Long.toString(line.id()), line.at(), line.type(), line.amount(), line.rideId(),
					line.rideId() == null ? null : names.get(line.rideId()).code()))
			.toList(), lines.nextCursor());
	}

	/** @param date any day of the period, in Addis Ababa; {@code null} for today */
	public Earnings earnings(UUID driverId, EarningsPeriod period, LocalDate date) {
		LocalDate today = LocalDate.ofInstant(clock.instant(), TimeConfig.ADDIS_ABABA);
		LocalDate day = date == null ? today : date;
		if (day.isAfter(today)) {
			throw FieldErrors.of("date", "must not be in the future");
		}
		if (day.isBefore(today.minusMonths(EARLIEST_MONTHS))) {
			throw FieldErrors.of("date", "must be within the last " + EARLIEST_MONTHS + " months");
		}
		LocalDate from = switch (period) {
			case DAY -> day;
			case WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
			case MONTH -> day.withDayOfMonth(1);
		};
		LocalDate next = switch (period) {
			case DAY -> from.plusDays(1);
			case WEEK -> from.plusWeeks(1);
			case MONTH -> from.plusMonths(1);
		};
		LocalDate previous = switch (period) {
			case DAY -> from.minusDays(1);
			case WEEK -> from.minusWeeks(1);
			case MONTH -> from.minusMonths(1);
		};
		// While the period is running, its days so far are compared with as many days of the one before. That one can
		// be shorter: 31 March is compared with the whole of February.
		LocalDate comparedUntil = today.isBefore(next) ? previous.plusDays(from.until(today, ChronoUnit.DAYS) + 1) : from;
		// Both periods at once, so that they belong together.
		List<Day> all = earnings.days(driverId, startOf(previous), startOf(next));
		List<Day> before = all.stream()
			.filter(row -> row.date().isBefore(from) && row.date().isBefore(comparedUntil))
			.toList();
		List<Day> days = all.stream().filter(row -> !row.date().isBefore(from)).toList();
		Map<LocalDate, Day> byDate = days.stream().collect(Collectors.toMap(Day::date, Function.identity()));
		long cash = sum(days, Day::cashFaresMinor);
		long digital = sum(days, Day::digitalFaresMinor);
		long riders = sum(days, Day::riders);
		long seats = sum(days, Day::seatsOffered);
		return new Earnings(period, from, next.minusDays(1), Money.etb(sum(days, DriverWallets::net)),
				Money.etb(sum(before, DriverWallets::net)), Money.etb(cash + digital), Money.etb(cash),
				Money.etb(digital), Money.etb(sum(days, Day::pickupSurchargesMinor)),
				Money.etb(sum(days, Day::commissionMinor)), (int) sum(days, Day::trips),
				(int) riders,
				// A seat can be sold more than once on one ride, on different sections.
				seats == 0 ? null : (int) Math.min(100, Math.round(100.0 * riders / seats)),
				from.datesUntil(next).map(each -> {
					Day row = byDate.get(each);
					return new EarningsDay(each, Money.etb(row == null ? 0 : net(row)), row == null ? 0 : row.trips());
				}).toList());
	}

	private static Instant startOf(LocalDate day) {
		return day.atStartOfDay(TimeConfig.ADDIS_ABABA).toInstant();
	}

	private static long net(Day day) {
		return day.cashFaresMinor() + day.digitalFaresMinor() + day.pickupSurchargesMinor() - day.commissionMinor();
	}

	private static long sum(List<Day> days, ToLongFunction<Day> amount) {
		return days.stream().mapToLong(amount).sum();
	}

}
