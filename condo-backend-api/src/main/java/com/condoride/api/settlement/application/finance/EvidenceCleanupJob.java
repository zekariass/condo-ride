package com.condoride.api.settlement.application.finance;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Daily at night in Addis Ababa: upload objects and evidence that nobody needs any more. */
@DisallowConcurrentExecution
public class EvidenceCleanupJob implements Job {

	private final TransferEvidence evidence;

	EvidenceCleanupJob(TransferEvidence evidence) {
		this.evidence = evidence;
	}

	@Override
	public void execute(JobExecutionContext context) {
		evidence.cleanUp();
	}

}
