package com.condoride.api.demand.application;

import java.util.List;

import com.condoride.api.admin.application.Rule;
import com.condoride.api.admin.application.Rule.Field;
import com.condoride.api.admin.application.Rule.Unit;
import com.condoride.api.demand.domain.Ranking.Weights;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.SimpleScheduleBuilder;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class DemandConfig {

	/** In hundredths. Time always counts, so that the weights are never all zero. */
	@Bean
	Rule rankingRule(DemandProperties properties) {
		Weights usual = properties.weights();
		return new Rule(RideSearches.RANKING, usual.version(),
				List.of(points("time", usual.time(), 5), points("originWalk", usual.originWalk(), 0),
						points("destinationWalk", usual.destinationWalk(), 0), points("fare", usual.fare(), 0),
						points("reliability", usual.reliability(), 0), points("fill", usual.fill(), 0)));
	}

	private static Field points(String name, double usual, int min) {
		return new Field(name, Unit.POINTS, (int) Math.round(usual * 100), min, 100);
	}

	@Bean
	JobDetail searchPurgeJob() {
		return JobBuilder.newJob(SearchPurgeJob.class).withIdentity("search-purge", "demand").storeDurably().build();
	}

	@Bean
	JobDetail routeAlertDispatchJob() {
		return JobBuilder.newJob(RouteAlertDispatchJob.class)
			.withIdentity("route-alert-dispatch", "demand")
			.storeDurably()
			.build();
	}

	@Bean
	Trigger routeAlertDispatchTrigger(JobDetail routeAlertDispatchJob) {
		return TriggerBuilder.newTrigger()
			.forJob(routeAlertDispatchJob)
			.withIdentity("route-alert-dispatch", "demand")
			.withSchedule(
					SimpleScheduleBuilder.repeatSecondlyForever(30).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

	@Bean
	Trigger searchPurgeTrigger(JobDetail searchPurgeJob) {
		return TriggerBuilder.newTrigger()
			.forJob(searchPurgeJob)
			.withIdentity("search-purge", "demand")
			.withSchedule(
					SimpleScheduleBuilder.repeatHourlyForever(24).withMisfireHandlingInstructionNextWithRemainingCount())
			.build();
	}

}
