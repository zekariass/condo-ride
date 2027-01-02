package com.condoride.api.payment.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 30 seconds: payments whose webhook did not come, or comes never ({@link PaymentChecks}). */
@DisallowConcurrentExecution
public class PaymentCheckJob implements Job {

	private final PaymentChecks checks;

	PaymentCheckJob(PaymentChecks checks) {
		this.checks = checks;
	}

	@Override
	public void execute(JobExecutionContext context) {
		checks.run();
	}

}
