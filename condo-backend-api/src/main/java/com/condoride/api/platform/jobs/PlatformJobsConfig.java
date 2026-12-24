package com.condoride.api.platform.jobs;

import com.condoride.api.platform.events.OutboxResubmissionJob;
import com.condoride.api.platform.web.idempotency.IdempotencyPurgeJob;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Platform jobs on the clustered Quartz store (technical design §11.2). Each module registers its own jobs the
 * same way: a durable {@link JobDetail} plus a {@link Trigger}. Misfires are skipped, not replayed in bulk.
 */
@Configuration(proxyBeanMethods = false)
class PlatformJobsConfig {

	@Bean
	JobDetail outboxResubmissionJob() {
		return JobBuilder.newJob(OutboxResubmissionJob.class)
			.withIdentity("outbox-resubmission", "platform")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger outboxResubmissionTrigger(JobDetail outboxResubmissionJob) {
		return TriggerBuilder.newTrigger()
			.forJob(outboxResubmissionJob)
			.withIdentity("outbox-resubmission", "platform")
			.withSchedule(SimpleScheduleBuilder.repeatMinutelyForever(1).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	JobDetail idempotencyPurgeJob() {
		return JobBuilder.newJob(IdempotencyPurgeJob.class)
			.withIdentity("idempotency-purge", "platform")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger idempotencyPurgeTrigger(JobDetail idempotencyPurgeJob) {
		return TriggerBuilder.newTrigger()
			.forJob(idempotencyPurgeJob)
			.withIdentity("idempotency-purge", "platform")
			.withSchedule(SimpleScheduleBuilder.repeatHourlyForever(1).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
