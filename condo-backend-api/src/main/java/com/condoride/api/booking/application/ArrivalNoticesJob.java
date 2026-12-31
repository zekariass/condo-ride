package com.condoride.api.booking.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 30 seconds: passengers whose vehicle is about to come ({@link ArrivalNotices}). */
@DisallowConcurrentExecution
public class ArrivalNoticesJob implements Job {

	private final ArrivalNotices notices;

	ArrivalNoticesJob(ArrivalNotices notices) {
		this.notices = notices;
	}

	@Override
	public void execute(JobExecutionContext context) {
		notices.run();
	}

}
