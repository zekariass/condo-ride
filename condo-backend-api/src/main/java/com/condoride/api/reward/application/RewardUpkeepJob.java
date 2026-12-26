package com.condoride.api.reward.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every hour: {@link RewardUpkeep}. */
@DisallowConcurrentExecution
public class RewardUpkeepJob implements Job {

	private final RewardUpkeep upkeep;

	RewardUpkeepJob(RewardUpkeep upkeep) {
		this.upkeep = upkeep;
	}

	@Override
	public void execute(JobExecutionContext context) {
		upkeep.run();
	}

}
