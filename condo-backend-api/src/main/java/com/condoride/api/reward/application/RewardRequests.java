package com.condoride.api.reward.application;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.admin.application.ApprovalQueries;
import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.admin.application.Approvals;
import com.condoride.api.admin.application.Approvals.NewRequest;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.reward.application.RewardTypes.ProgrammeStatus;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.DriverRewardStore;
import com.condoride.jooq.reward.tables.records.CreditsRecord;
import com.condoride.jooq.reward.tables.records.DriverAwardsRecord;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What spends Condo Ride's money, or takes something away from somebody, and therefore needs two people (payments
 * document §11): starting a programme, raising its budget, taking a reward back. {@link RewardDecisions} carries it out.
 */
@Service
public class RewardRequests {

	static final String START = "REWARD_START";

	static final String BUDGET = "REWARD_BUDGET";

	static final String REVERSAL = "REWARD_REVERSAL";

	static final String GIVEN = "REWARD_GIVEN";

	static final String PROGRAMME_ID = "programmeId";

	static final String VERSION = "version";

	static final String BEFORE_MINOR = "beforeMinor";

	static final String AMOUNT_MINOR = "amountMinor";

	private static final int MIN_REASON = 5;

	private final Approvals approvals;

	private final ApprovalQueries queries;

	private final Programmes programmes;

	private final DriverRewardStore awards;

	private final CreditStore credits;

	RewardRequests(Approvals approvals, ApprovalQueries queries, Programmes programmes, DriverRewardStore awards,
			CreditStore credits) {
		this.approvals = approvals;
		this.queries = queries;
		this.programmes = programmes;
		this.awards = awards;
		this.credits = credits;
	}

	/** @param version of the draft the caller has read */
	@Transactional
	public Approval start(UUID staffId, UUID id, int version, String reason) {
		ProgrammesRecord row = programmes.find(id);
		Programmes.require(row, ProgrammeStatus.DRAFT);
		Programmes.requireVersion(row, version);
		programmes.requireNotOver(row);
		Map<String, Object> summary = about(row);
		summary.put("amount", Money.etb(row.getBudgetMinor()));
		return send(staffId, START, RewardBudget.TARGET, id, Map.of(PROGRAMME_ID, id, VERSION, version), summary, reason);
	}

	@Transactional
	public Approval raiseBudget(UUID staffId, UUID id, Money budget, String reason) {
		ProgrammesRecord row = programmes.find(id);
		if (!Terms.is(row, ProgrammeStatus.PAUSED)) {
			Programmes.require(row, ProgrammeStatus.ACTIVE);
		}
		Money before = Money.etb(row.getBudgetMinor());
		if (!Money.ETB.equals(budget.currency()) || !budget.isGreaterThan(before)
				|| budget.isGreaterThan(ProgrammeInput.MAX_BUDGET)) {
			throw FieldErrors.of("budget", "must be more than now, in ETB, and at most "
					+ ProgrammeInput.MAX_BUDGET.amountMinor() + " santim");
		}
		Map<String, Object> summary = about(row);
		summary.put("amount", budget);
		summary.put("previousAmount", before);
		return send(staffId, BUDGET, RewardBudget.TARGET, id,
				Map.of(PROGRAMME_ID, id, BEFORE_MINOR, before.amountMinor(), AMOUNT_MINOR, budget.amountMinor()), summary,
				reason);
	}

	/** @param id of what somebody received, a driver or a passenger */
	@Transactional
	public Approval takeBack(UUID staffId, UUID id, String reason) {
		Optional<DriverAwardsRecord> award = awards.find(id);
		UUID programmeId;
		Map<String, Object> summary;
		if (award.isPresent()) {
			DriverAwardsRecord row = award.get();
			DriverAwards.requireOpen(row);
			programmeId = row.getProgrammeId();
			summary = about(programmes.find(programmeId));
			if (row.getAmountMinor() != null) {
				summary.put("amount", Money.etb(row.getAmountMinor()));
			}
			else {
				summary.put("journeys", row.getJourneysLeft());
			}
		}
		else {
			CreditsRecord row = credits.find(id).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			RideCredits.requireOpen(row);
			programmeId = row.getProgrammeId();
			summary = about(programmes.find(programmeId));
			summary.put("amount", Money.etb(row.getRemainingMinor()));
		}
		return send(staffId, REVERSAL, GIVEN, id, Map.of(PROGRAMME_ID, programmeId), summary, reason);
	}

	private static Map<String, Object> about(ProgrammesRecord row) {
		Map<String, Object> summary = new LinkedHashMap<>();
		summary.put("programmeId", row.getId());
		summary.put("programmeKind", row.getKind());
		return summary;
	}

	private Approval send(UUID staffId, String type, String targetType, UUID targetId, Map<String, Object> payload,
			Map<String, Object> summary, String typed) {
		String reason = typed.strip();
		if (reason.length() < MIN_REASON) {
			throw FieldErrors.of("reason", "must have at least " + MIN_REASON + " characters");
		}
		return queries.get(staffId, approvals
			.request(new NewRequest(type, targetType, targetId.toString(), payload, summary, reason, staffId)));
	}

}
