package com.condoride.api.platform.web.idempotency;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Hourly: deletes idempotency records older than their 24-hour retention. */
@DisallowConcurrentExecution
public class IdempotencyPurgeJob implements Job {

	private static final Logger log = LoggerFactory.getLogger(IdempotencyPurgeJob.class);

	private final IdempotencyStore store;

	IdempotencyPurgeJob(IdempotencyStore store) {
		this.store = store;
	}

	@Override
	public void execute(JobExecutionContext context) {
		int purged = store.purgeExpired();
		if (purged > 0) {
			log.info("Purged {} expired idempotency records", purged);
		}
	}

}
