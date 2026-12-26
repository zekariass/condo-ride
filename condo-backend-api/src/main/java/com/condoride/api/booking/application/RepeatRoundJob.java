package com.condoride.api.booking.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Hourly: days of repeating bookings that are not booked yet ({@link RepeatRound}). */
@DisallowConcurrentExecution
public class RepeatRoundJob implements Job {

	private final RepeatRound round;

	RepeatRoundJob(RepeatRound round) {
		this.round = round;
	}

	@Override
	public void execute(JobExecutionContext context) {
		round.run();
	}

}
