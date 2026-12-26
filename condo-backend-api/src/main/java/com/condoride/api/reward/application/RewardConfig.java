package com.condoride.api.reward.application;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.ApprovalHandler;
import com.condoride.api.admin.application.ApprovalTargets;
import com.condoride.api.reward.infrastructure.ProgrammeStore;
import org.quartz.CronScheduleBuilder;
import org.quartz.JobBuilder;
import org.quartz.JobDetail;
import org.quartz.Trigger;
import org.quartz.TriggerBuilder;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** What happens when a request of {@link RewardRequests} is approved, the names of its targets, and the hourly job. */
@Configuration(proxyBeanMethods = false)
class RewardConfig {

	@Bean
	ApprovalHandler rewardStartHandler(RewardDecisions decisions) {
		return new Handler(RewardRequests.START, decisions::start);
	}

	@Bean
	ApprovalHandler rewardBudgetHandler(RewardDecisions decisions) {
		return new Handler(RewardRequests.BUDGET, decisions::raiseBudget);
	}

	@Bean
	ApprovalHandler rewardReversalHandler(RewardDecisions decisions) {
		return new Handler(RewardRequests.REVERSAL, decisions::takeBack);
	}

	@Bean
	ApprovalTargets rewardProgrammeTargets(ProgrammeStore programmes) {
		return new Targets(RewardBudget.TARGET,
				ids -> programmes.findAll(ids.stream().map(UUID::fromString).toList())
					.values()
					.stream()
					.collect(Collectors.toMap(row -> row.getId().toString(), row -> row.getNameEn())));
	}

	@Bean
	ApprovalTargets givenRewardTargets(RewardedPeople people) {
		return new Targets(RewardRequests.GIVEN, people::of);
	}

	@Bean
	JobDetail rewardUpkeepJob() {
		return JobBuilder.newJob(RewardUpkeepJob.class).withIdentity("reward-upkeep", "reward").storeDurably().build();
	}

	@Bean
	Trigger rewardUpkeepTrigger(JobDetail rewardUpkeepJob) {
		return TriggerBuilder.newTrigger()
			.forJob(rewardUpkeepJob)
			.withIdentity("reward-upkeep", "reward")
			.withSchedule(
					CronScheduleBuilder.cronSchedule("0 20 * * * ?").withMisfireHandlingInstructionFireAndProceed())
			.build();
	}

	private record Handler(String type, Consumer<Approved> action) implements ApprovalHandler {

		@Override
		public void execute(Approved request) {
			action.accept(request);
		}

	}

	private record Targets(String targetType,
			Function<Collection<String>, Map<String, String>> names) implements ApprovalTargets {

		@Override
		public Map<String, String> labels(Collection<String> targetIds) {
			return names.apply(targetIds);
		}

	}

}
