package com.condoride.api.reward.api;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.reward.application.DriverAwards;
import com.condoride.api.reward.application.RewardViews.DriverRewards;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** What a driver can earn and has earned besides fares (API specification §2.5). */
@Tag(name = "Driver wallet")
@RestController
@RequestMapping("/v1/driver/rewards")
@PreAuthorize("hasRole('DRIVER')")
class DriverRewardController {

	private final DriverAwards awards;

	DriverRewardController(DriverAwards awards) {
		this.awards = awards;
	}

	@Operation(operationId = "getMyRewards", summary = "Free journeys, goals with my progress, and what I received")
	@GetMapping
	DriverRewards rewards() {
		return awards.rewards(CurrentUser.id());
	}

}
