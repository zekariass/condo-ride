package com.condoride.api.demand.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 30 seconds: messages about rides found for route alerts ({@link RouteAlertDispatch}). */
@DisallowConcurrentExecution
public class RouteAlertDispatchJob implements Job {

	private final RouteAlertDispatch dispatch;

	RouteAlertDispatchJob(RouteAlertDispatch dispatch) {
		this.dispatch = dispatch;
	}

	@Override
	public void execute(JobExecutionContext context) {
		dispatch.run();
	}

}
