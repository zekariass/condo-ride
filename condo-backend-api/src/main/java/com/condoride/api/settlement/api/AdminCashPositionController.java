package com.condoride.api.settlement.api;

import java.util.UUID;

import com.condoride.api.admin.application.ApprovalViews.Approval;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.settlement.application.finance.FinanceCommands.DriverLimitsRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.OverrideRequest;
import com.condoride.api.settlement.application.finance.FinanceCommands.SettlementRequest;
import com.condoride.api.settlement.application.finance.FinanceReads;
import com.condoride.api.settlement.application.finance.FinanceRequests;
import com.condoride.api.settlement.application.finance.FinanceViews.AdminLiability;
import com.condoride.api.settlement.application.finance.FinanceViews.AdminTransaction;
import com.condoride.api.settlement.application.finance.FinanceViews.CashPosition;
import com.condoride.api.settlement.application.finance.FinanceViews.CashPositionDetail;
import com.condoride.api.settlement.application.finance.FinanceViews.LiabilityFilter;
import com.condoride.api.settlement.application.finance.FinanceViews.PositionFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** What each driver owes, and the changes finance asks for (API specification §2.9.8). */
@Tag(name = "Admin: finance")
@RestController
@RequestMapping("/admin/v1/cash-positions")
@PreAuthorize(AdminFinanceRoles.READ_POSITIONS)
class AdminCashPositionController {

	private final FinanceReads reads;

	private final FinanceRequests requests;

	AdminCashPositionController(FinanceReads reads, FinanceRequests requests) {
		this.reads = reads;
		this.requests = requests;
	}

	@Operation(operationId = "adminListCashPositions", summary = "Drivers by unpaid commission, most owed first")
	@GetMapping
	CursorPage<CashPosition> list(@RequestParam(required = false) PositionFilter status,
			@RequestParam(required = false) @Size(max = 100) String query,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		return reads.positions(status, query, cursor, limit);
	}

	@Operation(operationId = "adminGetCashPosition",
			summary = "One driver with open requests and the last changes of cash eligibility")
	@GetMapping("/{driverId}")
	CashPositionDetail get(@PathVariable UUID driverId) {
		return reads.position(CurrentUser.id(), driverId, AdminFinanceRoles.finance() != null);
	}

	@Operation(operationId = "adminListLiabilities",
			summary = "Commission by ride: OPEN oldest first, CLOSED and all newest first")
	@GetMapping("/{driverId}/liabilities")
	CursorPage<AdminLiability> liabilities(@PathVariable UUID driverId,
			@RequestParam(required = false) LiabilityFilter status, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return reads.liabilities(driverId, status, cursor, limit);
	}

	@Operation(operationId = "adminListDriverTransactions", summary = "What moved on the driver's accounts, newest first")
	@GetMapping("/{driverId}/transactions")
	CursorPage<AdminTransaction> transactions(@PathVariable UUID driverId, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return reads.transactions(driverId, cursor, limit, AdminFinanceRoles.finance() != null);
	}

	@Operation(operationId = "adminRequestSettlement",
			summary = "Asks to record a transfer from the driver; REFERENCE_ALREADY_USED (409) for a known one")
	@PostMapping("/{driverId}/settlements")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	Approval requestSettlement(@PathVariable UUID driverId, @Valid @RequestBody SettlementRequest request) {
		return requests.settlement(CurrentUser.id(), driverId, request);
	}

	@Operation(operationId = "adminRequestCashOverride",
			summary = "Asks to allow cash until then whatever is owed, or to end that")
	@PostMapping("/{driverId}/override")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	Approval requestOverride(@PathVariable UUID driverId, @Valid @RequestBody OverrideRequest request) {
		return requests.override(CurrentUser.id(), driverId, request);
	}

	@Operation(operationId = "adminRequestDriverCashLimits",
			summary = "Asks for limits of the driver's own, or to return to the general ones")
	@PostMapping("/{driverId}/limits")
	@ResponseStatus(HttpStatus.ACCEPTED)
	@PreAuthorize(AdminFinanceRoles.REQUEST)
	@Idempotent
	Approval requestLimits(@PathVariable UUID driverId, @Valid @RequestBody DriverLimitsRequest request) {
		return requests.driverLimits(CurrentUser.id(), driverId, request);
	}

}
