package com.condoride.api.fleet.api;

import java.time.Duration;
import java.util.List;

import com.condoride.api.fleet.application.VehicleCategories;
import com.condoride.api.fleet.application.VehicleCategories.VehicleCategory;
import com.condoride.api.platform.web.ETags;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/** Reference data (API specification §2.2). */
@Tag(name = "Reference data")
@RestController
class VehicleCategoryController {

	private final VehicleCategories categories;

	private final JsonMapper json;

	VehicleCategoryController(VehicleCategories categories, JsonMapper json) {
		this.categories = categories;
		this.json = json;
	}

	@Operation(operationId = "listVehicleCategories", summary = "Active vehicle categories (ETag)")
	@GetMapping("/v1/vehicle-categories")
	ResponseEntity<List<VehicleCategory>> list(
			@RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
		return ETags.cacheable(categories.active(), json, ifNoneMatch,
				CacheControl.maxAge(Duration.ofMinutes(5)).cachePrivate());
	}

}
