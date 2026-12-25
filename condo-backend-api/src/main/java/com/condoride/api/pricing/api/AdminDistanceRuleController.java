package com.condoride.api.pricing.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.pricing.application.Actor;
import com.condoride.api.pricing.application.DistanceRules;
import com.condoride.api.pricing.application.PricingCommands.DistanceRuleInput;
import com.condoride.api.pricing.application.PricingCommands.ReturnReason;
import com.condoride.api.pricing.application.PricingViews.DistanceRule;
import com.condoride.api.pricing.domain.RuleStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Distance rules for finance staff (API specification §2.9.5). */
@Tag(name = "Admin: pricing")
@RestController
@RequestMapping("/admin/v1/distance-rules")
class AdminDistanceRuleController {

	private final DistanceRules distanceRules;

	AdminDistanceRuleController(DistanceRules distanceRules) {
		this.distanceRules = distanceRules;
	}

	@Operation(operationId = "adminListDistanceRules", summary = "Distance rules, newest first")
	@GetMapping
	@PreAuthorize(PricingRoles.READ)
	List<DistanceRule> list(@RequestParam(required = false) String categoryCode,
			@RequestParam(required = false) RuleStatus status) {
		return distanceRules.list(categoryCode, status);
	}

	@Operation(operationId = "adminCreateDistanceRule", summary = "New DRAFT version of the distance rule of a vehicle category")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(PricingRoles.EDIT)
	DistanceRule create(@Valid @RequestBody DistanceRuleInput request) {
		return distanceRules.create(Actor.officer(CurrentUser.id()), request);
	}

	@Operation(operationId = "adminUpdateDistanceRule", summary = "Replace the content of a DRAFT")
	@PutMapping("/{id}")
	@PreAuthorize(PricingRoles.EDIT)
	DistanceRule update(@PathVariable UUID id, @Valid @RequestBody DistanceRuleInput request) {
		return distanceRules.update(Actor.officer(CurrentUser.id()), id, request);
	}

	@Operation(operationId = "adminSubmitDistanceRule", summary = "DRAFT → PENDING_APPROVAL")
	@PostMapping("/{id}/submit")
	@PreAuthorize(PricingRoles.EDIT)
	DistanceRule submit(@PathVariable UUID id) {
		return distanceRules.submit(Actor.officer(CurrentUser.id()), id);
	}

	@Operation(operationId = "adminApproveDistanceRule",
			summary = "PENDING_APPROVAL → ACTIVE from effectiveFrom, replacing the one in effect then; 403 for its own authors")
	@PostMapping("/{id}/approve")
	@PreAuthorize(PricingRoles.DECIDE)
	DistanceRule approve(@PathVariable UUID id) {
		return distanceRules.approve(Actor.approver(CurrentUser.id()), id);
	}

	@Operation(operationId = "adminReturnDistanceRule",
			summary = "PENDING_APPROVAL → DRAFT with a reason; 403 for its own authors")
	@PostMapping("/{id}/return")
	@PreAuthorize(PricingRoles.DECIDE)
	DistanceRule returnToDraft(@PathVariable UUID id, @Valid @RequestBody ReturnReason request) {
		return distanceRules.returnToDraft(Actor.approver(CurrentUser.id()), id, request.reason());
	}

}
