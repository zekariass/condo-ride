package com.condoride.api.booking.application;

import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class BookingConfig {

	@Bean
	JobDetail holdExpiryJob() {
		return JobBuilder.newJob(HoldExpiryJob.class).withIdentity("hold-expiry", "booking").storeDurably().build();
	}

	@Bean
	Trigger holdExpiryTrigger(JobDetail holdExpiryJob) {
		return TriggerBuilder.newTrigger()
			.forJob(holdExpiryJob)
			.withIdentity("hold-expiry", "booking")
			.withSchedule(
					SimpleScheduleBuilder.repeatSecondlyForever(30).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
