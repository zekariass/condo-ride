package com.condoride.api.driver.application;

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
class DriverConfig {

	@Bean
	JobDetail documentExpiryJob() {
		return JobBuilder.newJob(DocumentExpiryJob.class).withIdentity("document-expiry", "driver").storeDurably().build();
	}

	/** After downtime over midnight the missed round runs once, at startup. */
	@Bean
	Trigger documentExpiryTrigger(JobDetail documentExpiryJob) {
		return TriggerBuilder.newTrigger()
			.forJob(documentExpiryJob)
			.withIdentity("document-expiry", "driver")
			.withSchedule(CronScheduleBuilder.dailyAtHourAndMinute(0, 10)
				.inTimeZone(TimeZone.getTimeZone(TimeConfig.ADDIS_ABABA))
				.withMisfireHandlingInstructionFireAndProceed())
			.build();
	}

	@Bean
	JobDetail driverPhotoJob() {
		return JobBuilder.newJob(DriverPhotoJob.class).withIdentity("driver-photos", "driver").storeDurably().build();
	}

	@Bean
	Trigger driverPhotoTrigger(JobDetail driverPhotoJob) {
		return TriggerBuilder.newTrigger()
			.forJob(driverPhotoJob)
			.withIdentity("driver-photos", "driver")
			.withSchedule(SimpleScheduleBuilder.repeatHourlyForever().withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
