package com.condoride.api.settlement.api;

import java.util.UUID;

import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.settlement.application.finance.FinanceCommands.EvidenceRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.GeneralLimitsRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.ReasonRequest;
import com.condoride.api.settlement.application.finance.FinanceReads;
import com.condoride.api.settlement.application.finance.FinanceRequests;
import com.condoride.api.settlement.application.finance.FinanceViews.GeneralCashLimits;
import com.condoride.api.settlement.application.finance.FinanceViews.EvidenceLink;
import com.condoride.api.settlement.application.finance.FinanceViews.EvidenceUpload;
import com.condoride.api.settlement.application.finance.FinanceViews.FinanceSummary;
import com.condoride.api.settlement.application.finance.TransferEvidence;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The finance overview, evidence, general limits and corrections of single liabilities (API specification §2.9.8). */
@Tag(name = "Admin: finance")
@RestController
@RequestMapping("/admin/v1")
@PreAuthorize(AdminFinanceRoles.READ)
class AdminFinanceController {

	private final FinanceReads reads;

	private final FinanceRequests requests;

	private final TransferEvidence evidence;

	AdminFinanceController(FinanceReads reads, FinanceRequests requests, TransferEvidence evidence) {
		this.reads = reads;
		this.requests = requests;
		this.evidence = evidence;
	}

	@Operation(operationId = "adminGetFinanceSummary", summary = "What drivers owe altogether, and this month")
	@GetMapping("/finance/summary")
	@PreAuthorize(AdminFinanceRoles.READ_POSITIONS)
	FinanceSummary summary() {
		return reads.summary();
	}

	@Operation(operationId = "adminStartEvidenceUpload",
			summary = "Announces the receipt of a transfer; PUT the file to the returned URL")
	@PostMapping("/finance/evidence")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	EvidenceUpload startUpload(@Valid @RequestBody EvidenceRequest request) {
		return evidence.startUpload(CurrentUser.id(), request);
	}

	@Operation(operationId = "adminViewApprovalEvidence", summary = "Signed link to the receipt, 5 minutes (audited)")
	@GetMapping("/approvals/{id}/evidence")
	EvidenceLink viewEvidence(@PathVariable UUID id) {
		return evidence.view(CurrentUser.id(), AdminFinanceRoles.finance(), id);
	}

	@Operation(operationId = "adminGetCashLimits", summary = "The general limits for unpaid cash commission")
	@GetMapping("/cash-limits")
	GeneralCashLimits limits() {
		return reads.limits(CurrentUser.id());
	}

	@Operation(operationId = "adminRequestCashLimits", summary = "Asks to change the general limits")
	@PostMapping("/cash-limits")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	Approval requestLimits(@Valid @RequestBody GeneralLimitsRequest request) {
		return requests.generalLimits(CurrentUser.id(), request);
	}

	@Operation(operationId = "adminRequestReversal",
			summary = "Asks to cancel the commission of a ride; what was paid for it becomes prepaid balance")
	@PostMapping("/liabilities/{id}/reversal")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	Approval requestReversal(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
		return requests.reversal(CurrentUser.id(), id, request.reason());
	}

	@Operation(operationId = "adminRequestWriteOff", summary = "Asks to give up the unpaid commission of a ride")
	@PostMapping("/liabilities/{id}/write-off")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	Approval requestWriteOff(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
		return requests.writeOff(CurrentUser.id(), id, request.reason());
	}

}
