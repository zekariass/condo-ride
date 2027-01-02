package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.TimeZone;

import com.condoride.api.admin.application.Rule.Field;
import com.condoride.api.admin.application.Rule.Unit;
import com.condoride.api.admin.application.Rule;
import com.condoride.api.booking.application.BookingProperties.CancellationPolicy;
import com.condoride.api.booking.infrastructure.BookingStore;
import com.condoride.api.platform.metrics.Level;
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

	/** Seats that nobody else can book although the time is over; the jobs end them within a minute. */
	@Bean
	Level bookingsLapsed(BookingStore bookings, BookingProperties properties, Clock clock) {
		return new Level("condoride.bookings.lapsed", "Bookings whose time ended minutes ago and that still hold seats",
				() -> {
					Instant since = clock.instant().minus(Duration.ofMinutes(2));
					return bookings.countLapsed(since.minus(properties.onlinePayments().grace()), since);
				});
	}

	/** The usual policy is what the terms of use promise, so a change can only be kinder. */
	@Bean
	Rule cancellationRule(BookingProperties properties) {
		CancellationPolicy usual = properties.cancellationPolicy();
		return new Rule(CancellationTerms.RULE, usual.version(),
				List.of(new Field("freeUntilMinutes", Unit.MINUTES, usual.freeUntilMinutes(), 0, usual.freeUntilMinutes()),
						new Field("feePercent", Unit.PERCENT, usual.feePercent(), 0, usual.feePercent())));
	}

	/** The driver answers {@code answer-lead} before the pickup, so the pickup has to be further away than that. */
	@Bean
	Rule joiningRule(RunProperties run) {
		int answerLead = (int) run.answerLead().toSeconds();
		return new Rule(JoiningRules.RULE, 1,
				List.of(Field.onOff("allowed", true),
						new Field("driverResponseSeconds", Unit.SECONDS, (int) run.driverResponse().toSeconds(), 30, 300),
						new Field("minPickupLeadSeconds", Unit.SECONDS, (int) run.minPickupLead().toSeconds(),
								answerLead + 60, 1800)));
	}

	@Bean
	Rule blockPickupRule() {
		return BlockPickups.rule();
	}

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

	@Bean
	JobDetail arrivalNoticesJob() {
		return JobBuilder.newJob(ArrivalNoticesJob.class)
			.withIdentity("arrival-notices", "booking")
			.storeDurably()
			.build();
	}

	/** As often as a new estimate can come. */
	@Bean
	Trigger arrivalNoticesTrigger(JobDetail arrivalNoticesJob) {
		return TriggerBuilder.newTrigger()
			.forJob(arrivalNoticesJob)
			.withIdentity("arrival-notices", "booking")
			.withSchedule(
					SimpleScheduleBuilder.repeatSecondlyForever(30).withMisfireHandlingInstructionNextWithRemainingCount())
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
