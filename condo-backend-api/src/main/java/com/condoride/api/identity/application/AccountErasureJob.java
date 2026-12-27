package com.condoride.api.identity.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Daily: erases closed accounts whose time to change one's mind is over. */
@DisallowConcurrentExecution
public class AccountErasureJob implements Job {

	private final AccountClosures closures;

	AccountErasureJob(AccountClosures closures) {
		this.closures = closures;
	}

	@Override
	public void execute(JobExecutionContext context) {
		closures.eraseDue();
	}

}
