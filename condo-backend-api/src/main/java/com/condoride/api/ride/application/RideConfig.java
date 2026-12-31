package com.condoride.api.ride.application;

import java.time.Clock;
import java.util.TimeZone;

import com.condoride.api.admin.application.Rule;
import com.condoride.api.platform.metrics.Level;
import com.condoride.api.platform.time.TimeConfig;
import com.condoride.api.platform.time.Tomorrow;
import com.condoride.api.ride.infrastructure.RideStore;
import org.quartz.CronScheduleBuilder;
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
	Level ridesInProgress(RideStore rides) {
		return new Level("condoride.rides.in.progress", "Rides on their way", rides::countInProgress);
	}

	@Bean
	Level ridesOverdue(RideStore rides, RideRunProperties run, Clock clock) {
		return new Level("condoride.rides.overdue", "Rides on their way long after their planned arrival",
				() -> rides.countInProgress(clock.instant().minus(run.overdueAfter())));
	}

	@Bean
	Rule waitingRule(RideRunProperties run) {
		return RideRules.waiting(run);
	}

	@Bean
	Rule bookingTimesRule(RideProperties properties) {
		return RideRules.bookingTimes(properties);
	}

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

	/** Runs again when the instance that ran it dies. */
	@Bean
	JobDetail tomorrowTripsJob() {
		return JobBuilder.newJob(TomorrowTripsJob.class)
			.withIdentity("tomorrow-reminders", "ride")
			.requestRecovery()
			.storeDurably()
			.build();
	}

	/** An evening without the application is made up for when it is back, as long as it is evening. */
	@Bean
	Trigger tomorrowTripsTrigger(JobDetail tomorrowTripsJob) {
		return TriggerBuilder.newTrigger()
			.forJob(tomorrowTripsJob)
			.withIdentity("tomorrow-reminders", "ride")
			.withSchedule(CronScheduleBuilder
				.dailyAtHourAndMinute(Tomorrow.REMINDED_AT.getHour(), Tomorrow.REMINDED_AT.getMinute())
				.inTimeZone(TimeZone.getTimeZone(TimeConfig.ADDIS_ABABA))
				.withMisfireHandlingInstructionFireAndProceed())
			.build();
	}

}
