package com.condoride.api.driver.api;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.driver.application.DocumentReview;
import com.condoride.api.driver.application.DriverReview;
import com.condoride.api.driver.application.DriverViews.DocumentLink;
import com.condoride.api.driver.application.DriverViews.DriverDetail;
import com.condoride.api.driver.application.DriverViews.DriverDocument;
import com.condoride.api.driver.application.DriverViews.QueueItem;
import com.condoride.api.driver.application.VehicleReview;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.fleet.application.VehicleDetails.AdminVehicle;
import com.condoride.api.platform.web.paging.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

/** Driver verification in the staff console (API specification §2.9.2, Figma A02). Every call that decides is audited. */
@Tag(name = "Admin: driver verification")
@RestController
@RequestMapping("/admin/v1")
@PreAuthorize(StaffActor.OVERSEE)
class AdminDriverController {

	private final DriverReview drivers;

	private final DocumentReview documents;

	private final VehicleReview vehicles;

	AdminDriverController(DriverReview drivers, DocumentReview documents, VehicleReview vehicles) {
		this.drivers = drivers;
		this.documents = documents;
		this.vehicles = vehicles;
	}

	@Operation(operationId = "adminListDrivers", summary = "Driver queue, oldest submission first")
	@GetMapping("/drivers")
	CursorPage<QueueItem> list(@RequestParam(required = false) DriverStatus status,
			@RequestParam(required = false) @Size(max = 100) String query, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return drivers.list(status, query, cursor, limit);
	}

	@Operation(operationId = "adminCountDrivers", summary = "Number of drivers in every status")
	@GetMapping("/drivers/counts")
	Map<DriverStatus, Integer> counts() {
		return drivers.counts();
	}

	@Operation(operationId = "adminGetDriver", summary = "One driver with documents, vehicles and history (audited)")
	@GetMapping("/drivers/{id}")
	DriverDetail get(@PathVariable UUID id) {
		return drivers.detail(StaffActor.current(), id);
	}

	@Operation(operationId = "adminStartDriverReview", summary = "SUBMITTED → UNDER_REVIEW")
	@PostMapping("/drivers/{id}/start-review")
	@PreAuthorize(StaffActor.DECIDE)
	DriverDetail startReview(@PathVariable UUID id) {
		return drivers.startReview(StaffActor.current(), id);
	}

	@Operation(operationId = "adminRequestDriverChanges", summary = "UNDER_REVIEW → CHANGES_REQUESTED; the driver sees the note")
	@PostMapping("/drivers/{id}/request-changes")
	@PreAuthorize(StaffActor.DECIDE)
	DriverDetail requestChanges(@PathVariable UUID id, @Valid @RequestBody ReviewNote request) {
		return drivers.requestChanges(StaffActor.current(), id, request.note().strip());
	}

	@Operation(operationId = "adminApproveDriver",
			summary = "UNDER_REVIEW → APPROVED; INVALID_STATE (409) with blockers while something is not approved")
	@PostMapping("/drivers/{id}/approve")
	@PreAuthorize(StaffActor.DECIDE)
	DriverDetail approve(@PathVariable UUID id) {
		return drivers.approve(StaffActor.current(), id);
	}

	@Operation(operationId = "adminRejectDriver", summary = "UNDER_REVIEW → REJECTED")
	@PostMapping("/drivers/{id}/reject")
	@PreAuthorize(StaffActor.DECIDE)
	DriverDetail reject(@PathVariable UUID id, @Valid @RequestBody ReviewReason request) {
		return drivers.reject(StaffActor.current(), id, request.reason().strip());
	}

	@Operation(operationId = "adminSuspendDriver", summary = "APPROVED → SUSPENDED")
	@PostMapping("/drivers/{id}/suspend")
	DriverDetail suspend(@PathVariable UUID id, @Valid @RequestBody ReviewReason request) {
		return drivers.suspend(StaffActor.current(), id, request.reason().strip());
	}

	@Operation(operationId = "adminReinstateDriver",
			summary = "SUSPENDED → APPROVED; same document and vehicle conditions as an approval")
	@PostMapping("/drivers/{id}/reinstate")
	DriverDetail reinstate(@PathVariable UUID id) {
		return drivers.reinstate(StaffActor.current(), id);
	}

	@Operation(operationId = "adminViewDocument", summary = "Signed link to the file, 5 minutes (audited)")
	@GetMapping("/documents/{id}/view")
	DocumentLink viewDocument(@PathVariable UUID id) {
		return documents.view(StaffActor.current(), id);
	}

	@Operation(operationId = "adminApproveDocument", summary = "Approve a PENDING document, optionally correcting its expiry date")
	@PostMapping("/documents/{id}/approve")
	@PreAuthorize(StaffActor.DECIDE)
	DriverDocument approveDocument(@PathVariable UUID id,
			@RequestBody(required = false) DocumentApproval request) {
		return documents.approve(StaffActor.current(), id, request == null ? null : request.expiresOn());
	}

	@Operation(operationId = "adminRejectDocument", summary = "Reject a PENDING or APPROVED document; the driver sees the reason")
	@PostMapping("/documents/{id}/reject")
	@PreAuthorize(StaffActor.DECIDE)
	DriverDocument rejectDocument(@PathVariable UUID id, @Valid @RequestBody ReviewReason request) {
		return documents.reject(StaffActor.current(), id, request.reason().strip());
	}

	@Operation(operationId = "adminApproveVehicle",
			summary = "Approve a PENDING vehicle with its passenger seats; INVALID_STATE (409) while its documents are not approved")
	@PostMapping("/vehicles/{id}/approve")
	@PreAuthorize(StaffActor.DECIDE)
	AdminVehicle approveVehicle(@PathVariable UUID id, @Valid @RequestBody VehicleApproval request) {
		return vehicles.approve(StaffActor.current(), id, request.passengerSeats());
	}

	@Operation(operationId = "adminRejectVehicle", summary = "Reject a PENDING vehicle; the driver sees the reason")
	@PostMapping("/vehicles/{id}/reject")
	@PreAuthorize(StaffActor.DECIDE)
	AdminVehicle rejectVehicle(@PathVariable UUID id, @Valid @RequestBody ReviewReason request) {
		return vehicles.reject(StaffActor.current(), id, request.reason().strip());
	}

	record ReviewNote(@NotBlank @Size(max = 500) String note) {
	}

	record ReviewReason(@NotBlank @Size(max = 500) String reason) {
	}

	record DocumentApproval(@Schema(types = { "string", "null" }, format = "date") LocalDate expiresOn) {
	}

	record VehicleApproval(@Schema(description = "Without the driver; at most the category's maximum") @NotNull @Min(1) @Max(60) Integer passengerSeats) {
	}

}
