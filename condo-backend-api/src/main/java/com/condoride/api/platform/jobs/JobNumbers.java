package com.condoride.api.platform.jobs;

import java.time.Duration;

import io.micrometer.core.instrument.MeterRegistry;
import org.quartz.JobExecutionContext;
import org.quartz.JobExecutionException;
import org.quartz.Trigger;
import org.quartz.listeners.JobListenerSupport;
import org.quartz.listeners.TriggerListenerSupport;

import org.springframework.boot.quartz.autoconfigure.SchedulerFactoryBeanCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** How often each job ran, how long it took, whether it failed, and how often it was not run in time. */
@Configuration(proxyBeanMethods = false)
class JobNumbers {

	@Bean
	SchedulerFactoryBeanCustomizer jobNumbersCustomizer(MeterRegistry registry) {
		return factory -> {
			factory.setGlobalJobListeners(new Runs(registry));
			factory.setGlobalTriggerListeners(new Misfires(registry));
		};
	}

	static final class Runs extends JobListenerSupport {

		private final MeterRegistry registry;

		Runs(MeterRegistry registry) {
			this.registry = registry;
		}

		@Override
		public String getName() {
			return "job-numbers";
		}

		@Override
		public void jobWasExecuted(JobExecutionContext context, JobExecutionException failure) {
			registry
				.timer("condoride.jobs", "name", context.getJobDetail().getKey().getName(), "outcome",
						failure == null ? "ok" : "failed")
				.record(Duration.ofMillis(context.getJobRunTime()));
		}

	}

	static final class Misfires extends TriggerListenerSupport {

		private final MeterRegistry registry;

		Misfires(MeterRegistry registry) {
			this.registry = registry;
		}

		@Override
		public String getName() {
			return "job-misfires";
		}

		@Override
		public void triggerMisfired(Trigger trigger) {
			registry.counter("condoride.jobs.misfired", "name", trigger.getJobKey().getName()).increment();
		}

	}

}
