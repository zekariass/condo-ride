package com.condoride.api.demand.api;

import java.time.LocalDate;

import com.condoride.api.demand.application.DemandReports;
import com.condoride.api.demand.application.DemandViews.PeakReport;
import com.condoride.api.demand.application.DemandViews.UnmetDemand;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Demand and supply for operations, only in numbers (API specification §2.9.9). */
@Tag(name = "Admin: demand")
@RestController
@RequestMapping("/admin/v1/demand")
@PreAuthorize("hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER','ANALYST')")
class AdminDemandController {

	private final DemandReports reports;

	AdminDemandController(DemandReports reports) {
		this.reports = reports;
	}

	@Operation(operationId = "adminGetPeakDemand",
			summary = "People waiting and seats in the peak hours of one day, by route and direction; most seats short first")
	@GetMapping("/peak")
	PeakReport peak(@Parameter(description = "In Addis Ababa, 30 days back to 14 ahead; default today") @RequestParam(
			required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
		return reports.peak(date);
	}

	@Operation(operationId = "adminGetUnmetDemand",
			summary = "Route alerts that no ride of the next 7 days suits, and searches between places that no route joins")
	@GetMapping("/unmet")
	UnmetDemand unmet() {
		return reports.unmet();
	}

}
