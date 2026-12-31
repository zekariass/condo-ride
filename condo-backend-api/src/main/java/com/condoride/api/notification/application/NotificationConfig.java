package com.condoride.api.notification.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.condoride.api.notification.infrastructure.DeliveryStore;
import com.condoride.api.platform.metrics.Level;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class NotificationConfig {

	private static final String GROUP = "notification";

	@Bean
	Level messagesLate(DeliveryStore deliveries, Clock clock) {
		return new Level("condoride.messages.late.seconds", "How long the push or SMS that waits longest is late", () -> {
			Instant now = clock.instant();
			Instant oldest = deliveries.oldestDue(now);
			return oldest == null ? 0 : Duration.between(oldest, now).toSeconds();
		});
	}

	@Bean
	JobDetail messageDeliveryJob() {
		return job(MessageDeliveryJob.class, "message-delivery");
	}

	@Bean
	Trigger messageDeliveryTrigger(JobDetail messageDeliveryJob) {
		return trigger(messageDeliveryJob, SimpleScheduleBuilder.repeatSecondlyForever(15));
	}

	@Bean
	JobDetail pushReceiptsJob() {
		return job(PushReceiptsJob.class, "push-receipts");
	}

	@Bean
	Trigger pushReceiptsTrigger(JobDetail pushReceiptsJob) {
		return trigger(pushReceiptsJob, SimpleScheduleBuilder.repeatMinutelyForever(5));
	}

	@Bean
	JobDetail messagePurgeJob() {
		return job(MessagePurgeJob.class, "message-purge");
	}

	@Bean
	Trigger messagePurgeTrigger(JobDetail messagePurgeJob) {
		return trigger(messagePurgeJob, SimpleScheduleBuilder.repeatHourlyForever(24));
	}

	private static JobDetail job(Class<? extends Job> type, String name) {
		return JobBuilder.newJob(type).withIdentity(name, GROUP).storeDurably().build();
	}

	private static Trigger trigger(JobDetail job, SimpleScheduleBuilder schedule) {
		return TriggerBuilder.newTrigger()
			.forJob(job)
			.withIdentity(job.getKey().getName(), GROUP)
			.withSchedule(schedule.withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
