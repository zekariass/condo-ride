package com.condoride.api.reward.application;

import java.util.UUID;

/** Events of the reward module, published in the transaction of the change (outbox, technical design §11.1). */
public final class RewardEvents {

	private RewardEvents() {
	}

	/** It runs again, or has more money to give: who waited for a reward gets it now. */
	public record ProgrammeResumed(UUID eventId, UUID programmeId) {
	}

}
