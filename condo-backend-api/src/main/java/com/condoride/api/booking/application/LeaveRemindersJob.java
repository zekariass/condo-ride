package com.condoride.api.booking.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every minute: passengers who have to leave for their stop ({@link LeaveReminders}). */
@DisallowConcurrentExecution
public class LeaveRemindersJob implements Job {

	private final LeaveReminders reminders;

	LeaveRemindersJob(LeaveReminders reminders) {
		this.reminders = reminders;
	}

	@Override
	public void execute(JobExecutionContext context) {
		reminders.run();
	}

}
