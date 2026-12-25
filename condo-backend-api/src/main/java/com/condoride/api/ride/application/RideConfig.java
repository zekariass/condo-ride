package com.condoride.api.ride.application;

import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class RideConfig {

	@Bean
	JobDetail scheduleGenerationJob() {
		return JobBuilder.newJob(ScheduleGenerationJob.class)
			.withIdentity("schedule-generation", "ride")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger scheduleGenerationTrigger(JobDetail scheduleGenerationJob) {
		return TriggerBuilder.newTrigger()
			.forJob(scheduleGenerationJob)
			.withIdentity("schedule-generation", "ride")
			.withSchedule(
					SimpleScheduleBuilder.repeatHourlyForever(1).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
