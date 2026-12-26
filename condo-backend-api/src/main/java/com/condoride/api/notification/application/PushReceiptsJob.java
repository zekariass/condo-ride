package com.condoride.api.notification.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 5 minutes: what became of the pushes the provider accepted. */
@DisallowConcurrentExecution
public class PushReceiptsJob implements Job {

	private final MessageDelivery delivery;

	PushReceiptsJob(MessageDelivery delivery) {
		this.delivery = delivery;
	}

	@Override
	public void execute(JobExecutionContext context) {
		delivery.readReceipts();
	}

}
