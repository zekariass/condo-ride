package com.condoride.api.platform.events;

import java.time.Duration;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

import org.springframework.modulith.events.IncompleteEventPublications;

/**
 * Every minute: re-delivers outbox events (Spring Modulith event publications) whose listener has not completed
 * within {@link #GRACE}, for example after a crash or a failed listener. Listeners must be idempotent
 * (technical design §11.1); {@code platform.processed_events} helps them de-duplicate.
 */
@DisallowConcurrentExecution
public class OutboxResubmissionJob implements Job {

	static final Duration GRACE = Duration.ofMinutes(1);

	private final IncompleteEventPublications incomplete;

	OutboxResubmissionJob(IncompleteEventPublications incomplete) {
		this.incomplete = incomplete;
	}

	@Override
	public void execute(JobExecutionContext context) {
		incomplete.resubmitIncompletePublicationsOlderThan(GRACE);
	}

}
