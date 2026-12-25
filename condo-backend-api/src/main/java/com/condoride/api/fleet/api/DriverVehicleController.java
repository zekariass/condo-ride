package com.condoride.api.fleet.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.fleet.application.VehicleDetails.Vehicle;
import com.condoride.api.fleet.application.VehicleService;
import com.condoride.api.fleet.application.VehicleService.VehicleInput;
import com.condoride.api.fleet.application.Vehicles.Relation;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** The caller's own vehicles (API specification §2.5). */
@Tag(name = "Driver: vehicles")
@RestController
@RequestMapping("/v1/driver/vehicles")
class DriverVehicleController {

	private static final String TEXT = "^(?=.*\\S)[^\\p{Cntrl}<>]{1,60}$";

	private static final String OPTIONAL_TEXT = "^[^\\p{Cntrl}<>]{0,60}$";

	private final VehicleService vehicles;

	DriverVehicleController(VehicleService vehicles) {
		this.vehicles = vehicles;
	}

	@Operation(operationId = "listMyVehicles", summary = "Vehicles the caller may drive, oldest first")
	@GetMapping
	List<Vehicle> list() {
		UUID driverId = CurrentUser.id();
		return vehicles.ofDriver(driverId).stream().map(view -> Vehicle.of(view, driverId)).toList();
	}

	@Operation(operationId = "registerVehicle",
			summary = "Register a vehicle (PENDING); a plate already registered is a field error on plateNumber")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Vehicle register(@Valid @RequestBody NewVehicle request) {
		return vehicles.register(CurrentUser.id(),
				new VehicleInput(request.categoryCode(), request.plateCode(), request.plateRegion(),
						request.plateNumber(), request.make(), request.model(), request.colourEn(), request.colourAm(),
						request.modelYear(), request.relation()));
	}

	@Operation(operationId = "updateMyVehicle",
			summary = "Change a PENDING or REJECTED vehicle the caller registered; REJECTED returns to PENDING")
	@PatchMapping("/{id}")
	Vehicle update(@PathVariable UUID id, @Valid @RequestBody VehiclePatch request) {
		return vehicles.change(CurrentUser.id(), id,
				new VehicleInput(request.categoryCode(), request.plateCode(), request.plateRegion(),
						request.plateNumber(), request.make(), request.model(), request.colourEn(), request.colourAm(),
						request.modelYear(), request.relation()));
	}

	@Schema(name = "NewVehicle")
	record NewVehicle(@NotBlank @Size(max = 32) String categoryCode, @NotBlank @Size(max = 20) String plateCode,
			@NotBlank @Size(max = 20) String plateRegion, @NotBlank @Size(max = 20) String plateNumber,
			@NotBlank @Pattern(regexp = TEXT) String make, @NotBlank @Pattern(regexp = TEXT) String model,
			@NotBlank @Pattern(regexp = TEXT) String colourEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = OPTIONAL_TEXT) String colourAm,
			@NotNull Integer modelYear, @NotNull Relation relation) {
	}

	/** Absent or {@code null} members keep their value; an empty {@code colourAm} clears it. */
	@Schema(name = "VehiclePatch")
	record VehiclePatch(@Schema(types = { "string", "null" }) @Size(max = 32) String categoryCode,
			@Schema(types = { "string", "null" }) @Size(max = 20) String plateCode,
			@Schema(types = { "string", "null" }) @Size(max = 20) String plateRegion,
			@Schema(types = { "string", "null" }) @Size(max = 20) String plateNumber,
			@Schema(types = { "string", "null" }) @Pattern(regexp = TEXT) String make,
			@Schema(types = { "string", "null" }) @Pattern(regexp = TEXT) String model,
			@Schema(types = { "string", "null" }) @Pattern(regexp = TEXT) String colourEn,
			@Schema(types = { "string", "null" }) @Pattern(regexp = OPTIONAL_TEXT) String colourAm,
			@Schema(types = { "integer", "null" }) Integer modelYear,
			@Schema(types = { "string", "null" }) Relation relation) {
	}

}
