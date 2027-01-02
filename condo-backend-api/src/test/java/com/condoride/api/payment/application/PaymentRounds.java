package com.condoride.api.payment.application;

import java.util.UUID;

import org.jooq.DSLContext;

/** Lets tests of other modules say when the provider is asked. */
public final class PaymentRounds {

	private final PaymentChecks checks;

	private final DSLContext db;

	public PaymentRounds(org.springframework.context.ApplicationContext context) {
		this.checks = context.getBean(PaymentChecks.class);
		this.db = context.getBean(DSLContext.class);
	}

	/** The platform's switch. Whoever turns it on turns it off again: all tests share the database. */
	public static void online(DSLContext db, boolean on) {
		db.execute("UPDATE admin.feature_flags SET enabled = ? WHERE key = 'digital_payments'", on);
	}

	/** Asks about this payment, as if its time had come. */
	public void check(UUID payment) {
		db.execute("UPDATE payment.payment_intents SET next_check_at = now() - interval '1 second' "
				+ "WHERE id = ? AND next_check_at IS NOT NULL", payment);
		checks.run();
	}

	/** Asks about what is due now. */
	public void run() {
		checks.run();
	}

}
