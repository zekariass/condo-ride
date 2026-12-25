package com.condoride.api.settlement.api;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.settlement.application.CheckViews.Checks;
import com.condoride.api.settlement.application.FinanceChecks;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The nightly checks of ledger, liabilities and cash positions (API specification §2.9). */
@Tag(name = "Admin: finance")
@RestController
@RequestMapping("/admin/v1/finance/checks")
class FinanceCheckController {

	private final FinanceChecks checks;

	FinanceCheckController(FinanceChecks checks) {
		this.checks = checks;
	}

	@Operation(operationId = "adminGetFinanceChecks", summary = "Result of the last run")
	@GetMapping
	@PreAuthorize("hasAnyRole('FINANCE_OFFICER','FINANCE_APPROVER','PLATFORM_ADMIN')")
	Checks latest() {
		return checks.latest();
	}

	@Operation(operationId = "adminRunFinanceChecks",
			summary = "Check now; a wrong cash position is repaired, anything else is only reported")
	@PostMapping("/run")
	@PreAuthorize("hasAnyRole('FINANCE_OFFICER','FINANCE_APPROVER')")
	Checks run() {
		return checks.run(CurrentUser.id());
	}

}
