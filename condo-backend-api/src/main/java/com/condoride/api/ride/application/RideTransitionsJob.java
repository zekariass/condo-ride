package com.condoride.api.ride.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every minute: rides that get ready, fall through or are overdue ({@link RideTransitions}). */
@DisallowConcurrentExecution
public class RideTransitionsJob implements Job {

	private final RideTransitions transitions;

	RideTransitionsJob(RideTransitions transitions) {
		this.transitions = transitions;
	}

	@Override
	public void execute(JobExecutionContext context) {
		transitions.run();
	}

}
