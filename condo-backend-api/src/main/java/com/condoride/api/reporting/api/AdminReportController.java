package com.condoride.api.reporting.api;

import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.reporting.application.Dashboard;
import com.condoride.api.reporting.application.ReportViews.Hours;
import com.condoride.api.reporting.application.ReportViews.Overview;
import com.condoride.api.reporting.application.ReportViews.ReportTime;
import com.condoride.api.reporting.application.ReportViews.RouteReport;
import com.condoride.api.reporting.application.RouteReports;
import com.condoride.api.reporting.application.RouteReports.ReportQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Trips, seats, demand and money in numbers (API specification §2.9.13). */
@Tag(name = "Admin: reports")
@RestController
@RequestMapping("/admin/v1/reports")
@PreAuthorize("hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER','ANALYST')")
class AdminReportController {

	private final Dashboard dashboard;

	private final RouteReports reports;

	AdminReportController(Dashboard dashboard, RouteReports reports) {
		this.dashboard = dashboard;
		this.reports = reports;
	}

	@Operation(operationId = "adminGetOverview",
			summary = "How today goes, against the same weekday last week at the same time of the day")
	@GetMapping("/overview")
	Overview overview() {
		return dashboard.overview();
	}

	@Operation(operationId = "adminGetSeatsByHour", summary = "Seats taken and free by hour of departure, on one day")
	@GetMapping("/hours")
	Hours hours(@Parameter(description = "In Addis Ababa, 30 days back to 14 ahead; default today") @RequestParam(
			required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate date) {
		return dashboard.hours(date);
	}

	@Operation(operationId = "adminGetRouteReport", summary = "Trips, seats, demand and money by route and direction")
	@GetMapping("/routes")
	RouteReport routes(
			@Parameter(description = "First day of departure in Addis Ababa; default the first of the month") @RequestParam(
					required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
			@Parameter(description = "Last day, included, at most 92 days with the first one; default today") @RequestParam(
					required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
			@Parameter(description = "Routes that start in this community, and those that come back to it") @RequestParam(
					required = false) UUID communityId,
			@Parameter(description = "Of the trips; what people looked for is not limited by it") @RequestParam(
					required = false) String vehicleCategory,
			@Parameter(description = "By the peak hours of each route") @RequestParam(
					defaultValue = "ALL") ReportTime time) {
		return reports.report(new ReportQuery(from, to, communityId, vehicleCategory, time));
	}

}
