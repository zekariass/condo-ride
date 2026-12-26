package com.condoride.api.reward.application;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import com.condoride.jooq.reward.tables.records.ProgrammesRecord;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Nothing is given that two people have not agreed to pay for. */
@Component
class RewardBudget {

	static final String TARGET = "REWARD_PROGRAMME";

	private final ProgrammeStore programmes;

	private final AuditTrail audit;

	RewardBudget(ProgrammeStore programmes, AuditTrail audit) {
		this.programmes = programmes;
		this.audit = audit;
	}

	/** Takes the amount from the budget; if that much is not left, takes nothing and the programme pauses. */
	@Transactional(propagation = Propagation.MANDATORY)
	boolean spend(ProgrammesRecord programme, long santim) {
		if (programmes.spend(programme.getId(), santim)) {
			return true;
		}
		if (programmes.pauseOutOfBudget(programme.getId())) {
			audit.record(AuditEntry.system("REWARD_PROGRAMME_OUT_OF_BUDGET", TARGET, programme.getId().toString()));
		}
		return false;
	}

}
