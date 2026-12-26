package com.condoride.api.booking.application;

import java.time.Duration;

import com.condoride.api.admin.application.Rules;
import com.condoride.api.admin.application.Rules.Values;

import org.springframework.stereotype.Component;

/** The {@link com.condoride.api.admin.application.Rule} for joining rides on their way (technical design §8.3). */
@Component
class JoiningRules {

	static final String RULE = "joining";

	private final Rules rules;

	JoiningRules(Rules rules) {
		this.rules = rules;
	}

	Joining current() {
		Values now = rules.current(RULE);
		return new Joining(now.on("allowed"), Duration.ofSeconds(now.get("driverResponseSeconds")),
				Duration.ofSeconds(now.get("minPickupLeadSeconds")));
	}

	/**
	 * @param allowed whether anybody may ask to join; requests already made are still answered
	 * @param driverResponse how long the driver may take to answer
	 * @param minPickupLead the vehicle needs at least this long to the pickup
	 */
	record Joining(boolean allowed, Duration driverResponse, Duration minPickupLead) {
	}

}
