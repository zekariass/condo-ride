package com.condoride.api.safety.application;

import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class SafetyConfig {

	private static final String GROUP = "safety";

	@Bean
	JobDetail helpTextsJob() {
		return job(HelpTextsJob.class, "help-texts");
	}

	@Bean
	Trigger helpTextsTrigger(JobDetail helpTextsJob) {
		return trigger(helpTextsJob, SimpleScheduleBuilder.repeatSecondlyForever(10));
	}

	@Bean
	JobDetail safetyPurgeJob() {
		return job(SafetyPurgeJob.class, "safety-purge");
	}

	@Bean
	Trigger safetyPurgeTrigger(JobDetail safetyPurgeJob) {
		return trigger(safetyPurgeJob, SimpleScheduleBuilder.repeatHourlyForever(24));
	}

	private static JobDetail job(Class<? extends Job> type, String name) {
		return JobBuilder.newJob(type).withIdentity(name, GROUP).storeDurably().build();
	}

	private static Trigger trigger(JobDetail job, SimpleScheduleBuilder schedule) {
		return TriggerBuilder.newTrigger()
			.forJob(job)
			.withIdentity(job.getKey().getName(), GROUP)
			.withSchedule(schedule.withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
