package com.condoride.api.pricing.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.pricing.application.Actor;
import com.condoride.api.pricing.application.FareTables;
import com.condoride.api.pricing.application.PricingCommands.FareTableInput;
import com.condoride.api.pricing.application.PricingCommands.ReturnReason;
import com.condoride.api.pricing.application.PricingViews.FareTable;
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

/** Fare tables for finance staff (API specification §2.9.5). */
@Tag(name = "Admin: pricing")
@RestController
@RequestMapping("/admin/v1/fare-tables")
class AdminFareTableController {

	private final FareTables fareTables;

	AdminFareTableController(FareTables fareTables) {
		this.fareTables = fareTables;
	}

	@Operation(operationId = "adminListFareTables", summary = "Fare tables, newest first")
	@GetMapping
	@PreAuthorize(PricingRoles.READ)
	List<FareTable> list(@RequestParam(required = false) UUID routeId,
			@RequestParam(required = false) String categoryCode,
			@RequestParam(required = false) RuleStatus status) {
		return fareTables.list(routeId, categoryCode, status);
	}

	@Operation(operationId = "adminGetFareTable", summary = "One fare table with its entries")
	@GetMapping("/{id}")
	@PreAuthorize(PricingRoles.READ)
	FareTable get(@PathVariable UUID id) {
		return fareTables.get(id);
	}

	@Operation(operationId = "adminCreateFareTable", summary = "New DRAFT version of the fixed fares of a route and vehicle category")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(PricingRoles.EDIT)
	FareTable create(@Valid @RequestBody FareTableInput request) {
		return fareTables.create(Actor.officer(CurrentUser.id()), request);
	}

	@Operation(operationId = "adminUpdateFareTable", summary = "Replace the content of a DRAFT")
	@PutMapping("/{id}")
	@PreAuthorize(PricingRoles.EDIT)
	FareTable update(@PathVariable UUID id, @Valid @RequestBody FareTableInput request) {
		return fareTables.update(Actor.officer(CurrentUser.id()), id, request);
	}

	@Operation(operationId = "adminSubmitFareTable", summary = "DRAFT → PENDING_APPROVAL")
	@PostMapping("/{id}/submit")
	@PreAuthorize(PricingRoles.EDIT)
	FareTable submit(@PathVariable UUID id) {
		return fareTables.submit(Actor.officer(CurrentUser.id()), id);
	}

	@Operation(operationId = "adminApproveFareTable",
			summary = "PENDING_APPROVAL → ACTIVE from effectiveFrom, replacing the one in effect then; 403 for its own authors")
	@PostMapping("/{id}/approve")
	@PreAuthorize(PricingRoles.DECIDE)
	FareTable approve(@PathVariable UUID id) {
		return fareTables.approve(Actor.approver(CurrentUser.id()), id);
	}

	@Operation(operationId = "adminReturnFareTable",
			summary = "PENDING_APPROVAL → DRAFT with a reason; 403 for its own authors")
	@PostMapping("/{id}/return")
	@PreAuthorize(PricingRoles.DECIDE)
	FareTable returnToDraft(@PathVariable UUID id, @Valid @RequestBody ReturnReason request) {
		return fareTables.returnToDraft(Actor.approver(CurrentUser.id()), id, request.reason());
	}

}
