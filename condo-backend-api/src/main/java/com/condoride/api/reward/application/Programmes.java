package com.condoride.api.reward.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.condoride.api.admin.application.ApprovalHandler.Approved;
import com.condoride.api.admin.application.ApprovalQueries;
import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.admin.application.StaffNames;
import com.condoride.api.fleet.application.VehicleCategories;
import com.condoride.api.fleet.application.VehicleCategories.VehicleCategory;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.reward.application.RewardEvents.ProgrammeResumed;
import com.condoride.api.reward.application.RewardTypes.Audience;
import com.condoride.api.reward.application.RewardTypes.Metric;
import com.condoride.api.reward.application.RewardTypes.ProgrammeKind;
import com.condoride.api.reward.application.RewardTypes.ProgrammeStatus;
import com.condoride.api.reward.application.RewardViews.Programme;
import com.condoride.api.reward.application.RewardViews.ProgrammeDetail;
import com.condoride.api.reward.application.RewardViews.RouteRef;
import com.condoride.api.reward.infrastructure.DriverRewardStore;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Programmes for drivers and campaigns for passengers, as staff run them (product requirements §18.3, §19). Drafts can
 * be changed; starting one and raising its budget need a second person ({@link RewardRequests}). The terms of a started
 * programme never change, because people rely on them.
 */
@Service
public class Programmes {

	private final ProgrammeStore programmes;

	private final DriverRewardStore rewards;

	private final ProgrammeRoutes routes;

	private final VehicleCategories categories;

	private final ApprovalQueries approvals;

	private final StaffNames staffNames;

	private final AuditTrail audit;

	private final ApplicationEventPublisher events;

	private final Clock clock;

	Programmes(ProgrammeStore programmes, DriverRewardStore rewards, ProgrammeRoutes routes,
			VehicleCategories categories, ApprovalQueries approvals, StaffNames staffNames, AuditTrail audit,
			ApplicationEventPublisher events, Clock clock) {
		this.programmes = programmes;
		this.rewards = rewards;
		this.routes = routes;
		this.categories = categories;
		this.approvals = approvals;
		this.staffNames = staffNames;
		this.audit = audit;
		this.events = events;
		this.clock = clock;
	}

	// ------------------------------------------------------------------------------------------------ reading

	/** Newest first; discarded drafts are left out. */
	public List<Programme> list(UUID viewer, Audience audience) {
		return views(viewer, programmes.list(audience.kinds()).stream().filter(row -> !discarded(row)).toList());
	}

	public ProgrammeDetail get(UUID viewer, UUID id) {
		ProgrammesRecord row = find(id);
		Map<UUID, String> names = staffNames.fullNames(Stream.of(row.getCreatedBy(), row.getApprovedBy())
			.filter(Objects::nonNull)
			.collect(Collectors.toSet()));
		return new ProgrammeDetail(views(viewer, List.of(row)).getFirst(), names.getOrDefault(row.getCreatedBy(), ""),
				row.getApprovedBy() == null ? null : names.getOrDefault(row.getApprovedBy(), ""), row.getActivatedAt(),
				row.getEndedAt(), rewards.waiting(id).size(),
				open(viewer, id).stream().map(Approval::type).distinct().sorted().toList());
	}

	private List<Programme> views(UUID viewer, List<ProgrammesRecord> rows) {
		List<UUID> ids = rows.stream().map(ProgrammesRecord::getId).toList();
		Map<UUID, List<RouteRef>> routesOf = routes.of(rows);
		Map<UUID, Integer> onTheWay = programmes.onTheWay(ids, Periods.keys(today()));
		Map<UUID, Integer> rewarded = programmes.rewarded(ids);
		return rows.stream()
			.map(row -> view(row, Terms.is(row, ProgrammeStatus.DRAFT) && asked(viewer, row.getId()),
					routesOf.get(row.getId()), onTheWay.getOrDefault(row.getId(), 0),
					rewarded.getOrDefault(row.getId(), 0)))
			.toList();
	}

	private static Programme view(ProgrammesRecord row, boolean waitingForApproval, List<RouteRef> routes, int onTheWay,
			int rewarded) {
		ProgrammeKind kind = Terms.kind(row);
		return new Programme(row.getId(), kind.audience(), kind, ProgrammeStatus.valueOf(row.getStatus()),
				row.getOutOfBudget(), waitingForApproval, row.getNameEn(), row.getNameAm(), row.getStartsOn(),
				row.getEndsOn(), Money.etb(row.getBudgetMinor()), Money.etb(row.getBudgetUsedMinor()),
				row.getMetric() == null ? null : Metric.valueOf(row.getMetric()), row.getThreshold(),
				row.getPeriod() == null ? null : Terms.period(row), row.getMinRiders(), row.getPeakOnly(),
				row.getStackable(), routes, List.of(row.getVehicleCategories()), money(row.getAmountMinor()),
				money(row.getFriendAmountMinor()), row.getPercent(), money(row.getMaxAmountMinor()),
				row.getFreeJourneys(), row.getValidDays(), money(row.getPerPersonCapMinor()), onTheWay, rewarded,
				row.getVersion());
	}

	private boolean asked(UUID viewer, UUID id) {
		return open(viewer, id).stream().anyMatch(request -> RewardRequests.START.equals(request.type()));
	}

	List<Approval> open(UUID viewer, UUID id) {
		return approvals.open(viewer, RewardRequests.PROGRAMME_ID, id.toString());
	}

	// ------------------------------------------------------------------------------------------------ drafts

	@Transactional
	public ProgrammeDetail create(UUID staffId, ProgrammeInput input) {
		ProgrammesRecord row = new ProgrammesRecord().setId(Ids.newId())
			.setStatus(ProgrammeStatus.DRAFT.name())
			.setOutOfBudget(false)
			.setBudgetUsedMinor(0L)
			.setCreatedBy(staffId)
			.setCreatedAt(now())
			.setVersion(0);
		apply(input, row);
		programmes.insert(row);
		ProgrammeDetail after = get(staffId, row.getId());
		audit.record(entry(staffId, "REWARD_PROGRAMME_CREATED", row.getId()).after(after.programme()));
		return after;
	}

	/** @param version the caller has seen */
	@Transactional
	public ProgrammeDetail update(UUID staffId, UUID id, int version, ProgrammeInput input) {
		ProgrammesRecord row = lockDraft(staffId, id);
		requireVersion(row, version);
		Programme before = get(staffId, id).programme();
		apply(input, row);
		programmes.update(row);
		ProgrammeDetail after = get(staffId, id);
		audit.record(entry(staffId, "REWARD_PROGRAMME_CHANGED", id).before(before).after(after.programme()));
		return after;
	}

	/** Nobody sees it any more. */
	@Transactional
	public void discard(UUID staffId, UUID id) {
		ProgrammesRecord row = lockDraft(staffId, id);
		programmes.update(row.setStatus(ProgrammeStatus.ENDED.name()).setEndedAt(now()));
		audit.record(entry(staffId, "REWARD_PROGRAMME_DISCARDED", id));
	}

	private void apply(ProgrammeInput input, ProgrammesRecord row) {
		input.apply(row, today(), input.routeIds() == null ? Set.of() : routes.known(input.routeIds()),
				categories.active().stream().map(VehicleCategory::code).collect(Collectors.toSet()));
	}

	/** While somebody decides about it, a draft stays as it was sent. */
	private ProgrammesRecord lockDraft(UUID staffId, UUID id) {
		ProgrammesRecord row = lock(id);
		require(row, ProgrammeStatus.DRAFT);
		if (asked(staffId, id)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.waiting");
		}
		return row;
	}

	// ------------------------------------------------------------------------------------------------ running

	/** Rides in the meantime do not count. */
	@Transactional
	public ProgrammeDetail pause(UUID staffId, UUID id, String reason) {
		ProgrammesRecord row = lock(id);
		require(row, ProgrammeStatus.ACTIVE);
		programmes.update(row.setStatus(ProgrammeStatus.PAUSED.name()));
		audit.record(entry(staffId, "REWARD_PROGRAMME_PAUSED", id).reason(reason));
		return get(staffId, id);
	}

	/** Pauses again at once when the budget is still not enough. */
	@Transactional
	public ProgrammeDetail resume(UUID staffId, UUID id, String reason) {
		ProgrammesRecord row = lock(id);
		require(row, ProgrammeStatus.PAUSED);
		requireNotOver(row);
		if (row.getBudgetMinor() - row.getBudgetUsedMinor() < Terms.dearest(row)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.noBudget");
		}
		run(row);
		audit.record(entry(staffId, "REWARD_PROGRAMME_RESUMED", id).reason(reason));
		return get(staffId, id);
	}

	/** For good. What was given stays, and invitations that were accepted are honoured. */
	@Transactional
	public ProgrammeDetail end(UUID staffId, UUID id, String reason) {
		ProgrammesRecord row = lock(id);
		if (!Terms.is(row, ProgrammeStatus.PAUSED)) {
			require(row, ProgrammeStatus.ACTIVE);
		}
		end(row);
		audit.record(entry(staffId, "REWARD_PROGRAMME_ENDED", id).reason(reason));
		return get(staffId, id);
	}

	/** Its last day is over. */
	@Transactional
	public void endOver(UUID id) {
		ProgrammesRecord row = lock(id);
		if (Terms.is(row, ProgrammeStatus.ACTIVE) || Terms.is(row, ProgrammeStatus.PAUSED)) {
			end(row);
			audit.record(AuditEntry.system("REWARD_PROGRAMME_ENDED", RewardBudget.TARGET, id.toString()));
		}
	}

	private void end(ProgrammesRecord row) {
		programmes.update(row.setStatus(ProgrammeStatus.ENDED.name()).setOutOfBudget(false).setEndedAt(now()));
	}

	private void run(ProgrammesRecord row) {
		programmes.update(row.setStatus(ProgrammeStatus.ACTIVE.name()).setOutOfBudget(false));
		events.publishEvent(new ProgrammeResumed(Ids.newId(), row.getId()));
	}

	// ------------------------------------------------------------------------------------------------ approved

	/** @param version of the draft that the request was about */
	@Transactional(propagation = Propagation.MANDATORY)
	void start(Approved request, UUID id, int version) {
		ProgrammesRecord row = lock(id);
		if (!Terms.is(row, ProgrammeStatus.DRAFT) || row.getVersion() != version) {
			throw changed();
		}
		requireNotOver(row);
		programmes.update(row.setStatus(ProgrammeStatus.ACTIVE.name())
			.setApprovedBy(request.approvedBy())
			.setActivatedAt(now()));
		audit.record(entry(request.approvedBy(), "REWARD_PROGRAMME_STARTED", id).reason(request.reason()));
	}

	/** Runs again when it had paused for want of money. @param before the budget that the request was about */
	@Transactional(propagation = Propagation.MANDATORY)
	void raiseBudget(Approved request, UUID id, long before, long budget) {
		ProgrammesRecord row = lock(id);
		if (row.getBudgetMinor() != before || Terms.is(row, ProgrammeStatus.ENDED)) {
			throw changed();
		}
		row.setBudgetMinor(budget);
		if (row.getOutOfBudget()) {
			run(row);
		}
		else {
			programmes.update(row);
		}
		audit.record(entry(request.approvedBy(), "REWARD_BUDGET_RAISED", id).before(Map.of("budgetMinor", before))
			.after(Map.of("budgetMinor", budget))
			.reason(request.reason()));
	}

	// ------------------------------------------------------------------------------------------------ rules

	ProgrammesRecord find(UUID id) {
		return programmes.find(id).filter(row -> !discarded(row)).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	void requireNotOver(ProgrammesRecord row) {
		if (row.getEndsOn() != null && row.getEndsOn().isBefore(today())) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.over");
		}
	}

	static void requireVersion(ProgrammesRecord row, int version) {
		if (row.getVersion() != version) {
			throw new ApiException(ErrorCode.PRECONDITION_FAILED);
		}
	}

	static void require(ProgrammesRecord row, ProgrammeStatus status) {
		if (!Terms.is(row, status)) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.reward.status");
		}
	}

	private static ApiException changed() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.reward.changed");
	}

	private static boolean discarded(ProgrammesRecord row) {
		return Terms.is(row, ProgrammeStatus.ENDED) && row.getActivatedAt() == null;
	}

	private ProgrammesRecord lock(UUID id) {
		return programmes.lock(id).filter(row -> !discarded(row)).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	private static AuditEntry entry(UUID staffId, String action, UUID id) {
		return AuditEntry.staff(staffId, action, RewardBudget.TARGET, id.toString());
	}

	private static Money money(Long santim) {
		return santim == null ? null : Money.etb(santim);
	}

	private LocalDate today() {
		return LocalDate.ofInstant(clock.instant(), TimeConfig.ADDIS_ABABA);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
