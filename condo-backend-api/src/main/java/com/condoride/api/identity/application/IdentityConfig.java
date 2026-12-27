package com.condoride.api.identity.application;

import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class IdentityConfig {

	@Bean
	JobDetail otpPurgeJob() {
		return JobBuilder.newJob(OtpPurgeJob.class).withIdentity("otp-purge", "identity").storeDurably().build();
	}

	@Bean
	Trigger otpPurgeTrigger(JobDetail otpPurgeJob) {
		return TriggerBuilder.newTrigger()
			.forJob(otpPurgeJob)
			.withIdentity("otp-purge", "identity")
			.withSchedule(SimpleScheduleBuilder.repeatHourlyForever(24).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	JobDetail accountErasureJob() {
		return JobBuilder.newJob(AccountErasureJob.class).withIdentity("account-erasure", "identity").storeDurably().build();
	}

	@Bean
	Trigger accountErasureTrigger(JobDetail accountErasureJob) {
		return TriggerBuilder.newTrigger()
			.forJob(accountErasureJob)
			.withIdentity("account-erasure", "identity")
			.withSchedule(SimpleScheduleBuilder.repeatHourlyForever(24).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
