package com.condoride.api.platform.jobs;

import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.quartz.Job;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.JobExecutionContext;
import org.quartz.Scheduler;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;
import org.quartz.impl.StdSchedulerFactory;

import org.springframework.scheduling.quartz.SchedulerFactoryBean;

import static org.assertj.core.api.Assertions.assertThat;

class JobNumbersTest {

	private static final CountDownLatch RAN = new CountDownLatch(2);

	public static class Works implements Job {

		@Override
		public void execute(JobExecutionContext context) {
			RAN.countDown();
		}

	}

	public static class Fails implements Job {

		@Override
		public void execute(JobExecutionContext context) {
			RAN.countDown();
			throw new IllegalStateException("on purpose");
		}

	}

	@Test
	void countsRunsFailuresAndMisfires() throws Exception {
		SimpleMeterRegistry registry = new SimpleMeterRegistry();
		SchedulerFactoryBean factory = new SchedulerFactoryBean();
		Properties properties = new Properties();
		properties.setProperty(StdSchedulerFactory.PROP_SCHED_INSTANCE_NAME, "job-numbers-test");
		properties.setProperty("org.quartz.threadPool.threadCount", "2");
		factory.setQuartzProperties(properties);
		factory.setWaitForJobsToCompleteOnShutdown(true);
		new JobNumbers().jobNumbersCustomizer(registry).customize(factory);
		factory.afterPropertiesSet();
		Scheduler scheduler = factory.getObject();
		Trigger works = now("works");
		scheduler.scheduleJob(job(Works.class, "works"), works);
		scheduler.scheduleJob(job(Fails.class, "fails"), now("fails"));
		scheduler.start();
		assertThat(RAN.await(20, TimeUnit.SECONDS)).isTrue();
		scheduler.getListenerManager().getTriggerListeners().forEach(listener -> listener.triggerMisfired(works));
		factory.destroy();

		assertThat(registry.get("condoride.jobs").tags("name", "works", "outcome", "ok").timer().count()).isEqualTo(1);
		assertThat(registry.get("condoride.jobs").tags("name", "fails", "outcome", "failed").timer().count()).isEqualTo(1);
		assertThat(registry.get("condoride.jobs.misfired").tag("name", "works").counter().count()).isEqualTo(1);
	}

	private static JobDetail job(Class<? extends Job> type, String name) {
		return JobBuilder.newJob(type).withIdentity(name).build();
	}

	private static Trigger now(String name) {
		return TriggerBuilder.newTrigger().withIdentity(name).startNow().build();
	}

}
