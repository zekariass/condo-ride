package com.condoride.api.admin.api;

import java.util.UUID;

import com.condoride.api.admin.application.ApprovalDesk;
import com.condoride.api.admin.application.ApprovalFilter;
import com.condoride.api.admin.application.ApprovalQueries;
import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.paging.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Changes that wait for a second person (API specification §2.9.7). All types so far belong to finance. */
@Tag(name = "Admin: approvals")
@RestController
@RequestMapping("/admin/v1/approvals")
@PreAuthorize("hasAnyRole('FINANCE_OFFICER','FINANCE_APPROVER')")
class AdminApprovalController {

	private static final String DECIDE = "hasRole('FINANCE_APPROVER')";

	private final ApprovalDesk desk;

	private final ApprovalQueries approvals;

	AdminApprovalController(ApprovalDesk desk, ApprovalQueries approvals) {
		this.desk = desk;
		this.approvals = approvals;
	}

	@Operation(operationId = "adminListApprovals", summary = "Approval requests, newest first; DECIDED: all that are not PENDING, latest decision first")
	@GetMapping
	CursorPage<Approval> list(@RequestParam(required = false) ApprovalFilter status,
			@RequestParam(required = false) @Size(max = 64) String type,
			@RequestParam(required = false) @Size(max = 64) String targetId,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		return approvals.list(CurrentUser.id(), status, type, targetId, cursor, limit);
	}

	@Operation(operationId = "adminGetApproval", summary = "One approval request")
	@GetMapping("/{id}")
	Approval get(@PathVariable UUID id) {
		return approvals.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminApprove",
			summary = "PENDING → EXECUTED: carries the change out; OWN_REQUEST (403) for the person who asked")
	@PostMapping("/{id}/approve")
	@PreAuthorize(DECIDE)
	@Idempotent
	Approval approve(@PathVariable UUID id, @Valid @RequestBody ApprovalVersion request) {
		return desk.approve(CurrentUser.id(), id, request.version());
	}

	@Operation(operationId = "adminReject", summary = "PENDING → REJECTED; OWN_REQUEST (403) for the person who asked")
	@PostMapping("/{id}/reject")
	@PreAuthorize(DECIDE)
	@Idempotent
	Approval reject(@PathVariable UUID id, @Valid @RequestBody ApprovalRejection request) {
		return desk.reject(CurrentUser.id(), id, request.version(), request.reason());
	}

	@Operation(operationId = "adminWithdrawApproval", summary = "PENDING → WITHDRAWN, by the person who asked")
	@PostMapping("/{id}/withdraw")
	@Idempotent
	Approval withdraw(@PathVariable UUID id, @Valid @RequestBody ApprovalVersion request) {
		return desk.withdraw(CurrentUser.id(), id, request.version());
	}

	@Schema(name = "ApprovalVersion")
	record ApprovalVersion(@NotNull Integer version) {
	}

	@Schema(name = "ApprovalRejection")
	record ApprovalRejection(@NotNull Integer version, @NotBlank @Size(min = 5, max = 500) String reason) {

		/** Before the length is checked, so that spaces do not count. */
		ApprovalRejection {
			reason = reason == null ? null : reason.strip();
		}

	}

}
