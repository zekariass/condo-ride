package com.condoride.api.pricing.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.pricing.application.Actor;
import com.condoride.api.pricing.application.CommissionRules;
import com.condoride.api.pricing.application.PricingCommands.CommissionRuleInput;
import com.condoride.api.pricing.application.PricingCommands.ReturnReason;
import com.condoride.api.pricing.application.PricingViews.CommissionRule;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Commission rules for finance staff (API specification §2.9.5). */
@Tag(name = "Admin: pricing")
@RestController
@RequestMapping("/admin/v1/commission-rules")
class AdminCommissionRuleController {

	private final CommissionRules commissionRules;

	AdminCommissionRuleController(CommissionRules commissionRules) {
		this.commissionRules = commissionRules;
	}

	@Operation(operationId = "adminListCommissionRules", summary = "Commission rules, newest first")
	@GetMapping
	@PreAuthorize(PricingRoles.READ)
	List<CommissionRule> list() {
		return commissionRules.list();
	}

	@Operation(operationId = "adminCreateCommissionRule", summary = "New DRAFT version of the commission of a scope")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(PricingRoles.EDIT)
	CommissionRule create(@Valid @RequestBody CommissionRuleInput request) {
		return commissionRules.create(Actor.officer(CurrentUser.id()), request);
	}

	@Operation(operationId = "adminUpdateCommissionRule", summary = "Replace the content of a DRAFT")
	@PutMapping("/{id}")
	@PreAuthorize(PricingRoles.EDIT)
	CommissionRule update(@PathVariable UUID id, @Valid @RequestBody CommissionRuleInput request) {
		return commissionRules.update(Actor.officer(CurrentUser.id()), id, request);
	}

	@Operation(operationId = "adminSubmitCommissionRule", summary = "DRAFT → PENDING_APPROVAL")
	@PostMapping("/{id}/submit")
	@PreAuthorize(PricingRoles.EDIT)
	CommissionRule submit(@PathVariable UUID id) {
		return commissionRules.submit(Actor.officer(CurrentUser.id()), id);
	}

	@Operation(operationId = "adminApproveCommissionRule",
			summary = "PENDING_APPROVAL → ACTIVE from effectiveFrom, replacing the one in effect then; 403 for its own authors")
	@PostMapping("/{id}/approve")
	@PreAuthorize(PricingRoles.DECIDE)
	CommissionRule approve(@PathVariable UUID id) {
		return commissionRules.approve(Actor.approver(CurrentUser.id()), id);
	}

	@Operation(operationId = "adminReturnCommissionRule",
			summary = "PENDING_APPROVAL → DRAFT with a reason; 403 for its own authors")
	@PostMapping("/{id}/return")
	@PreAuthorize(PricingRoles.DECIDE)
	CommissionRule returnToDraft(@PathVariable UUID id, @Valid @RequestBody ReturnReason request) {
		return commissionRules.returnToDraft(Actor.approver(CurrentUser.id()), id, request.reason());
	}

}
