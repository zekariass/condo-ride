package com.condoride.api.platform.jobs;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import com.condoride.api.platform.events.OutboxResubmissionJob;
import com.condoride.api.platform.metrics.Level;
import com.condoride.api.platform.web.idempotency.IdempotencyPurgeJob;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import static com.condoride.jooq.platform.Tables.EVENT_PUBLICATION;

/**
 * Platform jobs on the clustered Quartz store (technical design §11.2). Each module registers its own jobs the
 * same way: a durable {@link JobDetail} plus a {@link Trigger}. Misfires are skipped, not replayed in bulk.
 */
@Configuration(proxyBeanMethods = false)
class PlatformJobsConfig {

	/** Handled events are deleted, so whatever is there waits for its listener. */
	@Bean
	Level outboxOldest(DSLContext db, Clock clock) {
		return new Level("condoride.outbox.oldest.seconds", "Age of the oldest event that nobody has handled",
				() -> secondsSince(db.select(DSL.min(EVENT_PUBLICATION.PUBLICATION_DATE))
					.from(EVENT_PUBLICATION)
					.where(EVENT_PUBLICATION.COMPLETION_DATE.isNull())
					.fetchSingle()
					.value1(), clock));
	}

	@Bean
	Level outboxWaiting(DSLContext db) {
		return new Level("condoride.outbox.waiting", "Events that nobody has handled",
				() -> db.fetchCount(EVENT_PUBLICATION, EVENT_PUBLICATION.COMPLETION_DATE.isNull()));
	}

	private static long secondsSince(Instant oldest, Clock clock) {
		return oldest == null ? 0 : Math.max(0, Duration.between(oldest, clock.instant()).toSeconds());
	}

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
