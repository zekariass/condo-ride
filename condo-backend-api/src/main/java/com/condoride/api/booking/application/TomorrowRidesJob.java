package com.condoride.api.booking.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every evening: passengers with bookings for the next day ({@link TomorrowRides}). */
@DisallowConcurrentExecution
public class TomorrowRidesJob implements Job {

	private final TomorrowRides reminders;

	TomorrowRidesJob(TomorrowRides reminders) {
		this.reminders = reminders;
	}

	@Override
	public void execute(JobExecutionContext context) {
		reminders.run();
	}

}
