package com.condoride.api.ride.application;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import com.condoride.api.admin.application.Rule;
import com.condoride.api.admin.application.Rule.Field;
import com.condoride.api.admin.application.Rule.Unit;
import com.condoride.api.admin.application.Rules;
import com.condoride.api.admin.application.Rules.Values;

import org.springframework.stereotype.Component;

/** What staff can change about rides in the console. */
@Component
class RideRules {

	private static final String WAITING = "waiting";

	private static final int LONGEST_WAIT_MINUTES = 15;

	private static final String BOOKING_TIMES = "booking_times";

	private final Rules rules;

	private final RideRunProperties run;

	RideRules(Rules rules, RideRunProperties run) {
		this.rules = rules;
		this.run = run;
	}

	/** By vehicle category. The terms of use promise the usual time, so a change can only be longer. */
	static Rule waiting(RideRunProperties run) {
		List<Field> fields = new ArrayList<>();
		run.gracePeriods()
			.entrySet()
			.stream()
			.sorted(Map.Entry.comparingByKey())
			.forEach(entry -> fields.add(new Field(entry.getKey(), Unit.MINUTES, (int) entry.getValue().toMinutes(),
					(int) entry.getValue().toMinutes(), LONGEST_WAIT_MINUTES)));
		return new Rule(WAITING, 1, fields);
	}

	static Rule bookingTimes(RideProperties properties) {
		return new Rule(BOOKING_TIMES, 1, List.of(new Field("cutoffMinutes", Unit.MINUTES,
				properties.bookingCutoffMinutes(), 0, properties.maxBookingCutoffMinutes())));
	}

	/** How long a driver waits for missing passengers, by vehicle category code: one read for any number of rides. */
	Function<String, Duration> waiting() {
		Map<String, Integer> minutes = rules.current(WAITING).byName();
		return category -> minutes.containsKey(category) ? Duration.ofMinutes(minutes.get(category))
				: run.defaultGracePeriod();
	}

	/** Bookings close this long before the departure when the driver chooses nothing. */
	int bookingCutoffMinutes() {
		Values now = rules.current(BOOKING_TIMES);
		return now.get("cutoffMinutes");
	}

}
