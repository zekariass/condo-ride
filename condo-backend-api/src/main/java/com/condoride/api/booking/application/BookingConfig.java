package com.condoride.api.booking.application;

import java.util.TimeZone;

import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.time.Tomorrow;
import org.quartz.CronScheduleBuilder;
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
	JobDetail driverResponseExpiryJob() {
		return JobBuilder.newJob(DriverResponseExpiryJob.class)
			.withIdentity("driver-response-expiry", "booking")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger driverResponseExpiryTrigger(JobDetail driverResponseExpiryJob) {
		return TriggerBuilder.newTrigger()
			.forJob(driverResponseExpiryJob)
			.withIdentity("driver-response-expiry", "booking")
			.withSchedule(
					SimpleScheduleBuilder.repeatSecondlyForever(15).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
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

	@Bean
	JobDetail repeatRoundJob() {
		return JobBuilder.newJob(RepeatRoundJob.class).withIdentity("repeat-round", "booking").storeDurably().build();
	}

	@Bean
	Trigger repeatRoundTrigger(JobDetail repeatRoundJob) {
		return TriggerBuilder.newTrigger()
			.forJob(repeatRoundJob)
			.withIdentity("repeat-round", "booking")
			.withSchedule(
					SimpleScheduleBuilder.repeatHourlyForever(1).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	JobDetail leaveRemindersJob() {
		return JobBuilder.newJob(LeaveRemindersJob.class)
			.withIdentity("leave-reminders", "booking")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger leaveRemindersTrigger(JobDetail leaveRemindersJob) {
		return TriggerBuilder.newTrigger()
			.forJob(leaveRemindersJob)
			.withIdentity("leave-reminders", "booking")
			.withSchedule(
					SimpleScheduleBuilder.repeatMinutelyForever(1).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	/** Runs again when the instance that ran it dies. */
	@Bean
	JobDetail tomorrowRidesJob() {
		return JobBuilder.newJob(TomorrowRidesJob.class)
			.withIdentity("tomorrow-reminders", "booking")
			.requestRecovery()
			.storeDurably()
			.build();
	}

	/** An evening without the application is made up for when it is back, as long as it is evening. */
	@Bean
	Trigger tomorrowRidesTrigger(JobDetail tomorrowRidesJob) {
		return TriggerBuilder.newTrigger()
			.forJob(tomorrowRidesJob)
			.withIdentity("tomorrow-reminders", "booking")
			.withSchedule(CronScheduleBuilder
				.dailyAtHourAndMinute(Tomorrow.REMINDED_AT.getHour(), Tomorrow.REMINDED_AT.getMinute())
				.inTimeZone(TimeZone.getTimeZone(TimeConfig.ADDIS_ABABA))
				.withMisfireHandlingInstructionFireAndProceed())
			.build();
	}

}
