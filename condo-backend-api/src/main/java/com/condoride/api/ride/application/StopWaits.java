package com.condoride.api.ride.application;

import java.util.function.ToIntFunction;

import org.springframework.stereotype.Component;

/** How long drivers wait at a stop for passengers who are not there yet. */
@Component
public class StopWaits {

	private final RideRules rules;

	StopWaits(RideRules rules) {
		this.rules = rules;
	}

	/** In minutes, by vehicle category code: one read for any number of rides. */
	public ToIntFunction<String> minutes() {
		var waiting = rules.waiting();
		return category -> (int) waiting.apply(category).toMinutes();
	}

}
