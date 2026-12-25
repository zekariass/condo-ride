package com.condoride.api.admin.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Hourly: gives up approval requests that nobody decided in time. */
@DisallowConcurrentExecution
public class ApprovalExpiryJob implements Job {

	private static final Logger log = LoggerFactory.getLogger(ApprovalExpiryJob.class);

	private final ApprovalDesk approvals;

	ApprovalExpiryJob(ApprovalDesk approvals) {
		this.approvals = approvals;
	}

	@Override
	public void execute(JobExecutionContext context) {
		int total = 0;
		int expired;
		do {
			expired = approvals.expireOverdue();
			total += expired;
		}
		while (expired > 0);
		if (total > 0) {
			log.info("{} approval requests expired", total);
		}
	}

}
