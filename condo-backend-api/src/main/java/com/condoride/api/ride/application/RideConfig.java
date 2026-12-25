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
	JobDetail rideTransitionsJob() {
		return JobBuilder.newJob(RideTransitionsJob.class)
			.withIdentity("ride-transitions", "ride")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger rideTransitionsTrigger(JobDetail rideTransitionsJob) {
		return TriggerBuilder.newTrigger()
			.forJob(rideTransitionsJob)
			.withIdentity("ride-transitions", "ride")
			.withSchedule(
					SimpleScheduleBuilder.repeatMinutelyForever(1).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	JobDetail locationPartitionsJob() {
		return JobBuilder.newJob(LocationPartitionsJob.class)
			.withIdentity("location-partitions", "ride")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger locationPartitionsTrigger(JobDetail locationPartitionsJob) {
		return TriggerBuilder.newTrigger()
			.forJob(locationPartitionsJob)
			.withIdentity("location-partitions", "ride")
			.withSchedule(
					SimpleScheduleBuilder.repeatHourlyForever(24).withMisfireHandlingInstructionNextWithRemainingCount())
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
