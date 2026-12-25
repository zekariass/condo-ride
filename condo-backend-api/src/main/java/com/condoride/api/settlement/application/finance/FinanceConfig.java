package com.condoride.api.settlement.application.finance;

import java.util.TimeZone;

import com.condoride.api.platform.time.TimeConfig;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class FinanceConfig {

	@Bean
	JobDetail evidenceCleanupJob() {
		return JobBuilder.newJob(EvidenceCleanupJob.class)
			.withIdentity("evidence-cleanup", "settlement")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger evidenceCleanupTrigger(JobDetail evidenceCleanupJob) {
		return TriggerBuilder.newTrigger()
			.forJob(evidenceCleanupJob)
			.withIdentity("evidence-cleanup", "settlement")
			.withSchedule(CronScheduleBuilder.dailyAtHourAndMinute(3, 10)
				.inTimeZone(TimeZone.getTimeZone(TimeConfig.ADDIS_ABABA))
				.withMisfireHandlingInstructionFireAndProceed())
			.build();
	}

}
