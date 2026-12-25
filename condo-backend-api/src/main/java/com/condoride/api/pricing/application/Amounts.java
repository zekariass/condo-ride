package com.condoride.api.pricing.application;

import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.FieldErrors;

/** Checks of the amounts staff type in. */
final class Amounts {

	/** ETB 100,000: far above any fare, so a larger amount is a typing mistake (birr typed as santim, for example). */
	static final long MAX_MINOR = 10_000_000;

	private Amounts() {
	}

	static void check(FieldErrors errors, String field, Money amount, long minMinor) {
		if (!Money.ETB.equals(amount.currency())) {
			errors.add(field, "must be in ETB");
		}
		else if (amount.amountMinor() < minMinor || amount.amountMinor() > MAX_MINOR) {
			errors.add(field, "must be between " + minMinor + " and " + MAX_MINOR + " santim");
		}
	}

	/** A fare that staff type in must be payable as it is: rounding may not change it afterwards. */
	static void checkFare(FieldErrors errors, String field, Money amount, long stepMinor) {
		check(errors, field, amount, 1);
		if (amount.amountMinor() % stepMinor != 0) {
			errors.add(field, "must be a multiple of the rounding step (" + stepMinor + " santim)");
		}
	}

}
