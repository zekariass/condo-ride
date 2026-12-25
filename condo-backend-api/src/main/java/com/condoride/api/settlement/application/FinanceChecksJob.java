package com.condoride.api.settlement.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every night at 02:30 in Addis Ababa ({@link FinanceChecks}). */
@DisallowConcurrentExecution
public class FinanceChecksJob implements Job {

	private final FinanceChecks checks;

	FinanceChecksJob(FinanceChecks checks) {
		this.checks = checks;
	}

	@Override
	public void execute(JobExecutionContext context) {
		checks.run();
	}

}
