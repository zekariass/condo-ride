package com.condoride.api.settlement.application;

import java.util.TimeZone;

import com.condoride.api.platform.time.TimeConfig;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class SettlementConfig {

	@Bean
	JobDetail cashPositionUpkeepJob() {
		return JobBuilder.newJob(CashPositionUpkeepJob.class)
			.withIdentity("cash-position-upkeep", "settlement")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger cashPositionUpkeepTrigger(JobDetail cashPositionUpkeepJob) {
		return TriggerBuilder.newTrigger()
			.forJob(cashPositionUpkeepJob)
			.withIdentity("cash-position-upkeep", "settlement")
			.withSchedule(
					SimpleScheduleBuilder.repeatMinutelyForever(5).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	JobDetail financeChecksJob() {
		return JobBuilder.newJob(FinanceChecksJob.class)
			.withIdentity("finance-checks", "settlement")
			.storeDurably()
			.build();
	}

	/** A night without the application is made up for, once, when it is back. */
	@Bean
	Trigger financeChecksTrigger(JobDetail financeChecksJob) {
		return TriggerBuilder.newTrigger()
			.forJob(financeChecksJob)
			.withIdentity("finance-checks", "settlement")
			.withSchedule(CronScheduleBuilder.dailyAtHourAndMinute(2, 30)
				.inTimeZone(TimeZone.getTimeZone(TimeConfig.ADDIS_ABABA))
				.withMisfireHandlingInstructionFireAndProceed())
			.build();
	}

}
