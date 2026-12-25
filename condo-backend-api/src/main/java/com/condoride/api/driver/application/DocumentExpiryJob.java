package com.condoride.api.driver.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Daily, just after midnight in Addis Ababa: document expiry, suspensions and reminders ({@link DocumentExpiry}). */
@DisallowConcurrentExecution
public class DocumentExpiryJob implements Job {

	private final DocumentExpiry expiry;

	DocumentExpiryJob(DocumentExpiry expiry) {
		this.expiry = expiry;
	}

	@Override
	public void execute(JobExecutionContext context) {
		expiry.run();
	}

}
