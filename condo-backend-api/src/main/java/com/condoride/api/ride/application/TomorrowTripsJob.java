package com.condoride.api.ride.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every evening: drivers with rides on the next day ({@link TomorrowTrips}). */
@DisallowConcurrentExecution
public class TomorrowTripsJob implements Job {

	private final TomorrowTrips reminders;

	TomorrowTripsJob(TomorrowTrips reminders) {
		this.reminders = reminders;
	}

	@Override
	public void execute(JobExecutionContext context) {
		reminders.run();
	}

}
