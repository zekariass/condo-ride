package com.condoride.api.reward.application;

import java.util.Optional;
import java.util.UUID;

import com.condoride.api.admin.application.ApprovalHandler.Approved;
import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.reward.infrastructure.CreditStore;
import com.condoride.api.reward.infrastructure.DriverRewardStore;
import com.condoride.jooq.reward.tables.records.DriverAwardsRecord;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Carries out what {@link RewardRequests} asked for, once a second person has approved it. */
@Component
class RewardDecisions {

	private final Programmes programmes;

	private final DriverAwards driverAwards;

	private final RideCredits rideCredits;

	private final DriverRewardStore awards;

	private final CreditStore credits;

	private final AuditTrail audit;

	RewardDecisions(Programmes programmes, DriverAwards driverAwards, RideCredits rideCredits, DriverRewardStore awards,
			CreditStore credits, AuditTrail audit) {
		this.programmes = programmes;
		this.driverAwards = driverAwards;
		this.rideCredits = rideCredits;
		this.awards = awards;
		this.credits = credits;
		this.audit = audit;
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void start(Approved request) {
		programmes.start(request, UUID.fromString(request.targetId()), (int) number(request, RewardRequests.VERSION));
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void raiseBudget(Approved request) {
		programmes.raiseBudget(request, UUID.fromString(request.targetId()), number(request, RewardRequests.BEFORE_MINOR),
				number(request, RewardRequests.AMOUNT_MINOR));
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void takeBack(Approved request) {
		UUID id = UUID.fromString(request.targetId());
		Optional<DriverAwardsRecord> award = awards.lock(id);
		if (award.isPresent()) {
			driverAwards.takeBack(award.get(), request.approvedBy(), request.id());
		}
		else {
			rideCredits.takeBack(credits.lock(id).orElseThrow(), request.approvedBy(), request.id());
		}
		audit.record(AuditEntry.staff(request.approvedBy(), "REWARD_TAKEN_BACK", RewardRequests.GIVEN, request.targetId())
			.reason(request.reason()));
	}

	private static long number(Approved request, String member) {
		return ((Number) request.payload().get(member)).longValue();
	}

}
