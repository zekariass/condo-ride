package com.condoride.api.admin.application;

import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AdminConfig {

	@Bean
	JobDetail approvalExpiryJob() {
		return JobBuilder.newJob(ApprovalExpiryJob.class).withIdentity("approval-expiry", "admin").storeDurably().build();
	}

	@Bean
	Trigger approvalExpiryTrigger(JobDetail approvalExpiryJob) {
		return TriggerBuilder.newTrigger()
			.forJob(approvalExpiryJob)
			.withIdentity("approval-expiry", "admin")
			.withSchedule(SimpleScheduleBuilder.repeatHourlyForever(1).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
