package com.condoride.api.payment.application;

import com.condoride.api.admin.application.Rule;
import com.condoride.api.payment.infrastructure.PaymentStore;
import com.condoride.api.platform.metrics.Level;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class PaymentConfig {

	@Bean
	Rule cashRule(PaymentsProperties properties) {
		return CashPayment.rule(properties);
	}

	@Bean
	JobDetail paymentCheckJob() {
		return JobBuilder.newJob(PaymentCheckJob.class).withIdentity("payment-checks", "payment").storeDurably().build();
	}

	@Bean
	Trigger paymentCheckTrigger(JobDetail paymentCheckJob) {
		return TriggerBuilder.newTrigger()
			.forJob(paymentCheckJob)
			.withIdentity("payment-checks", "payment")
			.withSchedule(
					SimpleScheduleBuilder.repeatSecondlyForever(30).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	Level paymentExceptions(PaymentStore store) {
		return new Level("condoride.payment.exceptions", "Payments that somebody has to look into",
				store::countOpenExceptions);
	}

	@Bean
	Level refundsWaiting(PaymentStore store) {
		return new Level("condoride.payment.refunds.waiting", "Money that somebody has to send back",
				store::countWaitingRefunds);
	}

}
