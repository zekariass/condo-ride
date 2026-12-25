package com.condoride.api.ride.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Daily: partitions and retention of the location trail ({@link LocationPartitions}). */
@DisallowConcurrentExecution
public class LocationPartitionsJob implements Job {

	private final LocationPartitions partitions;

	LocationPartitionsJob(LocationPartitions partitions) {
		this.partitions = partitions;
	}

	@Override
	public void execute(JobExecutionContext context) {
		partitions.maintain();
	}

}
