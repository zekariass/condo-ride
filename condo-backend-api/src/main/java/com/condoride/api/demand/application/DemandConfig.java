package com.condoride.api.demand.application;

import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class DemandConfig {

	@Bean
	JobDetail searchPurgeJob() {
		return JobBuilder.newJob(SearchPurgeJob.class).withIdentity("search-purge", "demand").storeDurably().build();
	}

	@Bean
	JobDetail routeAlertDispatchJob() {
		return JobBuilder.newJob(RouteAlertDispatchJob.class)
			.withIdentity("route-alert-dispatch", "demand")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger routeAlertDispatchTrigger(JobDetail routeAlertDispatchJob) {
		return TriggerBuilder.newTrigger()
			.forJob(routeAlertDispatchJob)
			.withIdentity("route-alert-dispatch", "demand")
			.withSchedule(
					SimpleScheduleBuilder.repeatSecondlyForever(30).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	Trigger searchPurgeTrigger(JobDetail searchPurgeJob) {
		return TriggerBuilder.newTrigger()
			.forJob(searchPurgeJob)
			.withIdentity("search-purge", "demand")
			.withSchedule(
					SimpleScheduleBuilder.repeatHourlyForever(24).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
