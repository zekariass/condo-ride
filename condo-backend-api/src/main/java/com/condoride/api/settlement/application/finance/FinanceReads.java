package com.condoride.api.settlement.application.finance;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalQueries;
import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.admin.application.ApprovalViews.ApprovalDetails;
import com.condoride.api.admin.application.StaffNames;
import com.condoride.api.booking.application.RideRoutes;
import com.condoride.api.booking.application.RideRoutes.RouteName;
import com.condoride.api.driver.application.DriverDirectory;
import com.condoride.api.driver.application.DriverDirectory.DriverContact;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.payment.application.Refunds;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.ride.application.Rides;
import com.condoride.api.ride.application.Rides.Ride;
import com.condoride.api.settlement.application.DriverStatements;
import com.condoride.api.settlement.application.DriverStatements.Line;
import com.condoride.api.settlement.application.SettlementProperties;
import com.condoride.api.settlement.application.finance.FinanceViews.AdminLiability;
import com.condoride.api.settlement.application.finance.FinanceViews.AdminTransaction;
import com.condoride.api.settlement.application.finance.FinanceViews.CashPosition;
import com.condoride.api.settlement.application.finance.FinanceViews.CashPositionDetail;
import com.condoride.api.settlement.application.finance.FinanceViews.EligibilityChange;
import com.condoride.api.settlement.application.finance.FinanceViews.FinanceSummary;
import com.condoride.api.settlement.application.finance.FinanceViews.GeneralCashLimits;
import com.condoride.api.settlement.application.finance.FinanceViews.LiabilityFilter;
import com.condoride.api.settlement.application.finance.FinanceViews.LiabilityRoute;
import com.condoride.api.settlement.application.finance.FinanceViews.PositionDriver;
import com.condoride.api.settlement.application.finance.FinanceViews.PositionFilter;
import com.condoride.api.settlement.application.finance.FinanceViews.PositionState;
import com.condoride.api.settlement.domain.CashLimits;
import com.condoride.api.settlement.domain.CashRule;
import com.condoride.api.settlement.domain.CashRule.Verdict;
import com.condoride.api.settlement.infrastructure.finance.LiabilityReads;
import com.condoride.api.settlement.infrastructure.finance.LiabilityReads.Liability;
import com.condoride.api.settlement.infrastructure.finance.PositionReads;
import com.condoride.api.settlement.infrastructure.finance.PositionReads.Selection;
import com.condoride.api.settlement.infrastructure.finance.PositionReads.Totals;
import com.condoride.jooq.settlement.tables.records.CashLimitsRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashEligibilityHistoryRecord;
import com.condoride.jooq.settlement.tables.records.DriverCashPositionsRecord;

import org.springframework.stereotype.Service;

/** What drivers owe, for the staff console (API specification §2.9.8). */
@Service
public class FinanceReads {

	private static final int HISTORY_LENGTH = 20;

	private final PositionReads positions;

	private final LiabilityReads liabilities;

	private final DriverMoney money;

	private final DriverStatements statements;

	private final DriverDirectory drivers;

	private final ApprovalQueries approvals;

	private final StaffNames staffNames;

	private final RideRoutes rideRoutes;

	private final Rides rides;

	private final Vehicles vehicles;

	private final Refunds refunds;

	private final SettlementProperties properties;

	private final Clock clock;

	FinanceReads(PositionReads positions, LiabilityReads liabilities, DriverMoney money, DriverStatements statements,
			DriverDirectory drivers, ApprovalQueries approvals, StaffNames staffNames, RideRoutes rideRoutes,
			Rides rides, Vehicles vehicles, Refunds refunds, SettlementProperties properties, Clock clock) {
		this.positions = positions;
		this.liabilities = liabilities;
		this.money = money;
		this.statements = statements;
		this.drivers = drivers;
		this.approvals = approvals;
		this.staffNames = staffNames;
		this.rideRoutes = rideRoutes;
		this.rides = rides;
		this.vehicles = vehicles;
		this.refunds = refunds;
		this.properties = properties;
		this.clock = clock;
	}

	public FinanceSummary summary() {
		Totals totals = positions.totals(properties.warningAtPercent(), clock.instant());
		Instant month = startOfMonth(clock);
		return new FinanceSummary(Money.etb(totals.outstandingMinor()), totals.owing(), totals.restricted(),
				totals.nearLimit(), approvals.countPending(), Money.etb(positions.commissionSince(month)),
				Money.etb(positions.settledSince(month)), refunds.waiting().count());
	}

	/** In Addis Ababa. */
	static Instant startOfMonth(Clock clock) {
		return LocalDate.now(clock.withZone(TimeConfig.ADDIS_ABABA))
			.withDayOfMonth(1)
			.atStartOfDay(TimeConfig.ADDIS_ABABA)
			.toInstant();
	}

	/**
	 * Most owed first. Drivers without a position (no cash commission yet) are not listed.
	 *
	 * @param query part of a name, or at least the last 4 digits of the phone number
	 */
	public CursorPage<CashPosition> positions(PositionFilter filter, String query, String cursor,
			Integer requestedLimit) {
		int limit = Cursors.limit(requestedLimit);
		Set<UUID> matching = query == null || query.isBlank() ? null : drivers.matching(query);
		List<DriverCashPositionsRecord> rows = positions.list(selection(filter), matching,
				properties.warningAtPercent(), clock.instant(), positionAfter(cursor), limit + 1);
		List<DriverCashPositionsRecord> page = rows.subList(0, Math.min(limit, rows.size()));
		List<CashPosition> items = views(page);
		if (rows.size() <= limit) {
			return CursorPage.last(items);
		}
		DriverCashPositionsRecord last = page.getLast();
		return new CursorPage<>(items,
				Cursors.encode(last.getOutstandingMinor().toString(), last.getDriverId().toString()));
	}

	/** @param withApprovals whether the caller may see approval requests */
	public CashPositionDetail position(UUID viewer, UUID driverId, boolean withApprovals) {
		requireDriver(driverId);
		CashPosition position = views(List.of(positionOf(driverId))).getFirst();
		List<Approval> pending = withApprovals ? approvals.open(viewer, FinancePayload.DRIVER_ID, driverId.toString())
				: null;
		return CashPositionDetail.of(position, pending, history(driverId));
	}

	public CursorPage<AdminLiability> liabilities(UUID driverId, LiabilityFilter filter, String cursor,
			Integer requestedLimit) {
		requireDriver(driverId);
		int limit = Cursors.limit(requestedLimit);
		List<Liability> rows = liabilities.list(driverId, filter == null ? null : filter == LiabilityFilter.OPEN,
				liabilityAfter(cursor), limit + 1);
		List<Liability> page = rows.subList(0, Math.min(limit, rows.size()));
		List<UUID> rideIds = page.stream().map(Liability::rideId).toList();
		Map<UUID, RouteName> routes = rideRoutes.of(rideIds);
		Map<UUID, String> plates = plates(rideIds);
		List<AdminLiability> items = page.stream()
			.map(row -> view(row, routes.get(row.rideId()), plates.get(row.rideId())))
			.toList();
		if (rows.size() <= limit) {
			return CursorPage.last(items);
		}
		Liability last = page.getLast();
		return new CursorPage<>(items, Cursors.encode(last.createdAt().toString(), last.id().toString()));
	}

	/** @param withApprovals whether the caller may see approval requests and bank references */
	public CursorPage<AdminTransaction> transactions(UUID driverId, String cursor, Integer limit,
			boolean withApprovals) {
		requireDriver(driverId);
		CursorPage<Line> page = statements.page(driverId, cursor, limit);
		Map<UUID, RouteName> routes = rideRoutes
			.of(page.items().stream().map(Line::rideId).filter(Objects::nonNull).collect(Collectors.toSet()));
		Map<UUID, ApprovalDetails> decisions = withApprovals ? approvals
			.details(page.items().stream().map(Line::approvalId).filter(Objects::nonNull).collect(Collectors.toSet()))
				: Map.of();
		List<AdminTransaction> items = page.items().stream().map(line -> {
			RouteName route = line.rideId() == null ? null : routes.get(line.rideId());
			ApprovalDetails decision = line.approvalId() == null ? null : decisions.get(line.approvalId());
			return new AdminTransaction(Long.toString(line.id()), line.at(), line.type(), line.amount(),
					line.rideId(), route == null ? null : route.code(), withApprovals ? line.approvalId() : null,
					decision == null ? null : decision.reference());
		}).toList();
		return new CursorPage<>(items, page.nextCursor());
	}

	public GeneralCashLimits limits(UUID viewer) {
		Limits general = generalLimits();
		Approval pending = approvals.open(viewer, FinancePayload.GENERAL_LIMITS, "true").stream().findFirst().orElse(null);
		return new GeneralCashLimits(general.maxRides(), Money.etb(general.maxAmountMinor()), general.since(), pending,
				positions.countDriversWithOwnLimits(), properties.warningAtPercent());
	}

	DriverContact requireDriver(UUID driverId) {
		return drivers.find(driverId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** The driver's position; one that owes nothing under the limits in force when there is no row yet. */
	DriverCashPositionsRecord positionOf(UUID driverId) {
		return positions.find(driverId).orElseGet(() -> {
			Limits limits = positions.ownLimits(driverId)
				.map(own -> new Limits(own.getMaxRides(), own.getMaxAmountMinor(), own.getCreatedAt()))
				.orElseGet(this::generalLimits);
			DriverCashPositionsRecord none = new DriverCashPositionsRecord();
			none.setDriverId(driverId);
			none.setUnsettledRidesCount(0);
			none.setOutstandingMinor(0L);
			none.setMaxRidesThreshold(limits.maxRides());
			none.setMaxAmountThresholdMinor(limits.maxAmountMinor());
			return none;
		});
	}

	boolean hasOwnLimits(UUID driverId) {
		return positions.ownLimits(driverId).isPresent();
	}

	Limits generalLimits() {
		Optional<CashLimitsRecord> set = positions.generalLimits();
		return set.map(row -> new Limits(row.getMaxRides(), row.getMaxAmountMinor(), row.getCreatedAt()))
			.orElseGet(() -> new Limits(properties.defaultLimits().maxRides(),
					properties.defaultLimits().maxAmountMinor(), null));
	}

	private List<CashPosition> views(List<DriverCashPositionsRecord> rows) {
		List<UUID> ids = rows.stream().map(DriverCashPositionsRecord::getDriverId).toList();
		Map<UUID, DriverContact> contacts = drivers.findAll(ids);
		Map<UUID, Money> prepaid = money.prepaid(ids);
		Map<UUID, Instant> oldest = positions.oldestOwed(ids);
		Set<UUID> ownLimits = positions.withOwnLimits(ids);
		Instant now = clock.instant();
		return rows.stream().map(row -> {
			PositionState state = state(row, now);
			return new CashPosition(PositionDriver.of(contacts.get(row.getDriverId())), row.getUnsettledRidesCount(),
					row.getMaxRidesThreshold(), Money.etb(row.getOutstandingMinor()),
					Money.etb(row.getMaxAmountThresholdMinor()), prepaid.getOrDefault(row.getDriverId(), Money.etb(0)),
					state, state == PositionState.OVERRIDE ? row.getOverrideUntil() : null, oldest.get(row.getDriverId()),
					ownLimits.contains(row.getDriverId()));
		}).toList();
	}

	/** The same rules as the selection in {@link PositionReads}. */
	PositionState state(DriverCashPositionsRecord row, Instant now) {
		Verdict verdict = CashRule.judge(row.getUnsettledRidesCount(), row.getOutstandingMinor(),
				new CashLimits(row.getMaxRidesThreshold(), row.getMaxAmountThresholdMinor()),
				row.getOverrideUntil(), properties.warningAtPercent(), now);
		if (verdict.overrideUntil() != null) {
			return PositionState.OVERRIDE;
		}
		if (!verdict.eligible()) {
			return PositionState.RESTRICTED;
		}
		return verdict.warning() ? PositionState.NEAR_LIMIT : PositionState.OK;
	}

	private List<EligibilityChange> history(UUID driverId) {
		List<DriverCashEligibilityHistoryRecord> rows = positions.history(driverId, HISTORY_LENGTH);
		Map<UUID, String> names = staffNames.fullNames(rows.stream()
			.filter(row -> "STAFF".equals(row.getActorType()))
			.map(DriverCashEligibilityHistoryRecord::getActorId)
			.collect(Collectors.toSet()));
		return rows.stream()
			.map(row -> new EligibilityChange(row.getAt(), row.getCashEligible(), row.getReason(),
					row.getUnsettledRidesCount(), Money.etb(row.getOutstandingMinor()),
					row.getActorId() == null ? null : names.get(row.getActorId())))
			.toList();
	}

	/** By ride id: one read of the rides and one of their vehicles. */
	private Map<UUID, String> plates(List<UUID> rideIds) {
		if (rideIds.isEmpty()) {
			return Map.of();
		}
		Map<UUID, Ride> found = rides.findAll(rideIds);
		Map<UUID, String> plates = vehicles
			.plates(found.values().stream().map(Ride::vehicleId).collect(Collectors.toSet()));
		return found.values().stream().collect(Collectors.toMap(Ride::id, ride -> plates.get(ride.vehicleId())));
	}

	private static AdminLiability view(Liability row, RouteName route, String plate) {
		return new AdminLiability(row.id(), row.rideId(), new LiabilityRoute(route.code(), route.nameEn(), route.nameAm()),
				plate, row.completedAt(), Money.etb(row.cashFaresMinor()), Money.etb(row.amountMinor()),
				Money.etb(row.outstandingMinor()), row.status());
	}

	private static Selection selection(PositionFilter filter) {
		return switch (filter == null ? PositionFilter.ALL : filter) {
			case OWING -> Selection.OWING;
			case NEAR_LIMIT -> Selection.NEAR_LIMIT;
			case RESTRICTED -> Selection.RESTRICTED;
			case OWN_LIMITS -> Selection.OWN_LIMITS;
			case ALL -> null;
		};
	}

	private static PositionReads.Position positionAfter(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new PositionReads.Position(Long.parseLong(parts.get(0)), UUID.fromString(parts.get(1)));
		}
		catch (IllegalArgumentException ex) {
			throw invalidCursor();
		}
	}

	private static LiabilityReads.Position liabilityAfter(String cursor) {
		if (cursor == null || cursor.isBlank()) {
			return null;
		}
		List<String> parts = Cursors.decode(cursor, 2);
		try {
			return new LiabilityReads.Position(Instant.parse(parts.get(0)).truncatedTo(ChronoUnit.MICROS),
					UUID.fromString(parts.get(1)));
		}
		catch (DateTimeParseException | IllegalArgumentException ex) {
			throw invalidCursor();
		}
	}

	private static ApiException invalidCursor() {
		return new ApiException(ErrorCode.VALIDATION_FAILED, "problem.cursor.invalid");
	}

	/** @param since {@code null} for the configured ones */
	record Limits(int maxRides, long maxAmountMinor, Instant since) {
	}

}
