package com.condoride.api.safety.application;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.Job;
import org.quartz.JobExecutionContext;

/** Every 10 seconds: texts of calls for help that did not go out at once ({@link HelpTexts}). */
@DisallowConcurrentExecution
public class HelpTextsJob implements Job {

	private final HelpTexts texts;

	HelpTextsJob(HelpTexts texts) {
		this.texts = texts;
	}

	@Override
	public void execute(JobExecutionContext context) {
		texts.run();
	}

}
