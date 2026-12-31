package com.condoride.api.contact.application;

import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class ContactConfig {

	private static final String GROUP = "contact";

	@Bean
	JobDetail chatPurgeJob() {
		return JobBuilder.newJob(ChatPurgeJob.class).withIdentity("chat-purge", GROUP).storeDurably().build();
	}

	@Bean
	Trigger chatPurgeTrigger(JobDetail chatPurgeJob) {
		return TriggerBuilder.newTrigger()
			.forJob(chatPurgeJob)
			.withIdentity(chatPurgeJob.getKey().getName(), GROUP)
			.withSchedule(SimpleScheduleBuilder.repeatHourlyForever(24).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
