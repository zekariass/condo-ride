package com.condoride.api.payment.application;

import java.util.List;

import com.condoride.api.admin.application.Rule;
import com.condoride.api.admin.application.Rule.Field;
import com.condoride.api.admin.application.Rules;

import org.springframework.stereotype.Component;

/**
 * Whether the platform lets passengers pay drivers in cash (D-35). Staff switch it in the console. It is the first of
 * two consents: the driver gives the other one for each trip.
 */
@Component
public class CashPayment {

	static final String RULE = "cash";

	private static final String ALLOWED = "allowed";

	private final Rules rules;

	CashPayment(Rules rules) {
		this.rules = rules;
	}

	static Rule rule(PaymentsProperties properties) {
		return new Rule(RULE, 1, List.of(Field.onOff(ALLOWED, properties.cash())));
	}

	/** For new bookings only: what was booked in cash before stays as agreed. */
	public boolean on() {
		return rules.current(RULE).on(ALLOWED);
	}

}
