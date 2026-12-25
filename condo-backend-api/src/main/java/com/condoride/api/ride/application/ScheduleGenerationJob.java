package com.condoride.api.ride.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Hourly: rides of recurring schedules for the coming days ({@link ScheduleGenerator}). */
@DisallowConcurrentExecution
public class ScheduleGenerationJob implements Job {

	private final ScheduleGenerator generator;

	ScheduleGenerationJob(ScheduleGenerator generator) {
		this.generator = generator;
	}

	@Override
	public void execute(JobExecutionContext context) {
		generator.run();
	}

}
