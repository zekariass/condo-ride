package com.condoride.api.notification.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 15 seconds: what is due to be sent again, and what was not sent right after the commit. */
@DisallowConcurrentExecution
public class MessageDeliveryJob implements Job {

	private final MessageDelivery delivery;

	MessageDeliveryJob(MessageDelivery delivery) {
		this.delivery = delivery;
	}

	@Override
	public void execute(JobExecutionContext context) {
		delivery.run();
	}

}
