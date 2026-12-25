package com.condoride.api.fleet.api;

import java.util.UUID;

import com.condoride.api.fleet.application.VehicleDetails.AdminVehicle;
import com.condoride.api.fleet.application.VehicleService;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.platform.security.CurrentUser;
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

/**
 * Vehicles for staff (API specification §2.9.4). Approving and rejecting belong to the driver module, which owns the
 * documents they depend on. {@code PLATFORM_ADMIN} alone does not pass (W-18).
 */
@Tag(name = "Admin: vehicles")
@RestController
@RequestMapping("/admin/v1/vehicles")
@PreAuthorize("hasAnyRole('VERIFICATION_OFFICER','OPERATIONS_MANAGER')")
class AdminVehicleController {

	private final VehicleService vehicles;

	AdminVehicleController(VehicleService vehicles) {
		this.vehicles = vehicles;
	}

	@Operation(operationId = "adminListVehicles",
			summary = "Vehicles, oldest first, cursor-paged; query matches plate, make and model")
	@GetMapping
	CursorPage<AdminVehicle> list(@RequestParam(required = false) Status status,
			@RequestParam(required = false) @Size(max = 100) String query,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) @Min(1) @Max(100) Integer limit) {
		return vehicles.page(status, query, cursor, limit);
	}

	@Operation(operationId = "adminGetVehicle", summary = "One vehicle with its drivers")
	@GetMapping("/{id}")
	AdminVehicle get(@PathVariable UUID id) {
		return vehicles.details(id);
	}

	@Operation(operationId = "adminSuspendVehicle", summary = "APPROVED → SUSPENDED, with a reason the drivers see")
	@PostMapping("/{id}/suspend")
	AdminVehicle suspend(@PathVariable UUID id, @Valid @RequestBody VehicleReason request) {
		return vehicles.suspend(id, request.reason(), CurrentUser.id());
	}

	@Operation(operationId = "adminReinstateVehicle", summary = "SUSPENDED → APPROVED")
	@PostMapping("/{id}/reinstate")
	AdminVehicle reinstate(@PathVariable UUID id) {
		return vehicles.reinstate(id, CurrentUser.id());
	}

	@Operation(operationId = "adminAddVehicleDriver",
			summary = "Let another driver drive an APPROVED vehicle, after checking the owner's authorisation")
	@PostMapping("/{id}/drivers")
	@PreAuthorize("hasRole('VERIFICATION_OFFICER')")
	AdminVehicle addDriver(@PathVariable UUID id, @Valid @RequestBody NewVehicleDriver request) {
		return vehicles.addDriver(id, request.driverId(), request.reason(), CurrentUser.id());
	}

	@Operation(operationId = "adminRemoveVehicleDriver", summary = "End an added driver's authorisation")
	@PostMapping("/{id}/drivers/{driverId}/revoke")
	@PreAuthorize("hasRole('VERIFICATION_OFFICER')")
	AdminVehicle removeDriver(@PathVariable UUID id, @PathVariable UUID driverId,
			@Valid @RequestBody VehicleReason request) {
		return vehicles.removeDriver(id, driverId, request.reason(), CurrentUser.id());
	}

	@Schema(name = "VehicleReason")
	record VehicleReason(@NotBlank @Size(max = 500) String reason) {
	}

	/** @param reason what the officer checked, for the audit log */
	@Schema(name = "NewVehicleDriver")
	record NewVehicleDriver(@NotNull UUID driverId, @NotBlank @Size(max = 500) String reason) {
	}

}
