package com.condoride.api.settlement.api;

import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.settlement.application.finance.FinanceCommands.SentRefundRequest;
import com.condoride.api.settlement.application.finance.FinanceViews.EvidenceLink;
import com.condoride.api.settlement.application.finance.RefundDesk;
import com.condoride.api.settlement.application.finance.RefundViews.AdminRefund;
import com.condoride.api.settlement.application.finance.RefundViews.RefundContact;
import com.condoride.api.settlement.application.finance.RefundViews.RefundFilter;
import com.condoride.api.settlement.application.finance.RefundViews.RefundSummary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Money that goes back to passengers who paid online (API specification §2.9.8). */
@Tag(name = "Admin: finance")
@RestController
@RequestMapping("/admin/v1/refunds")
@PreAuthorize(AdminFinanceRoles.READ)
class AdminRefundController {

	private final RefundDesk refunds;

	AdminRefundController(RefundDesk refunds) {
		this.refunds = refunds;
	}

	@Operation(operationId = "adminListRefunds",
			summary = "To be sent, who waits longest first; or sent, the latest first")
	@GetMapping
	CursorPage<AdminRefund> list(@RequestParam(defaultValue = "TO_SEND") RefundFilter status,
			@Parameter(description = "A booking code, or at least the last 4 digits of the phone number") @RequestParam(
					required = false) @Size(max = 100) String query,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		return refunds.list(status, query, cursor, limit);
	}

	@Operation(operationId = "adminGetRefundSummary", summary = "How much is to be sent, and what was sent this month")
	@GetMapping("/summary")
	RefundSummary summary() {
		return refunds.summary();
	}

	@Operation(operationId = "adminGetRefund", summary = "One refund, with a masked phone number")
	@GetMapping("/{id}")
	AdminRefund get(@PathVariable UUID id) {
		return refunds.get(id);
	}

	@Operation(operationId = "adminGetRefundContact",
			summary = "The full phone number of the passenger; every reading is audited")
	@GetMapping("/{id}/contact")
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	ResponseEntity<RefundContact> contact(@PathVariable UUID id) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(refunds.contact(CurrentUser.id(), AdminFinanceRoles.finance(), id));
	}

	@Operation(operationId = "adminViewRefundEvidence", summary = "Signed link to the receipt, 5 minutes (audited)")
	@GetMapping("/{id}/evidence")
	EvidenceLink evidence(@PathVariable UUID id) {
		return refunds.evidence(CurrentUser.id(), AdminFinanceRoles.finance(), id);
	}

	@Operation(operationId = "adminRecordSentRefund",
			summary = "Records that the money was sent; a large refund waits for a finance approver first")
	@PostMapping("/{id}/sent")
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	AdminRefund sent(@PathVariable UUID id, @Valid @RequestBody SentRefundRequest request) {
		return refunds.sent(CurrentUser.id(), AdminFinanceRoles.finance(), id, request);
	}

}
