package com.condoride.api.settlement.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 5 minutes: overrides that have ended ({@link CashPositions#upkeep}). */
@DisallowConcurrentExecution
public class CashPositionUpkeepJob implements Job {

	private final CashPositions positions;

	CashPositionUpkeepJob(CashPositions positions) {
		this.positions = positions;
	}

	@Override
	public void execute(JobExecutionContext context) {
		positions.upkeep();
	}

}
