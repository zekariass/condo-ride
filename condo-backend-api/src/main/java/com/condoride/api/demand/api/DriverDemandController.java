package com.condoride.api.demand.api;

import java.util.List;

import com.condoride.api.demand.application.DemandViews.DemandPrompt;
import com.condoride.api.demand.application.PeakReads;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where riders need seats (API specification §3.16). An invitation to publish, never a dispatch. */
@Tag(name = "Driver: demand")
@RestController
@RequestMapping("/v1/driver/demand")
@PreAuthorize("hasRole('DRIVER')")
class DriverDemandController {

	private final PeakReads peaks;

	DriverDemandController(PeakReads peaks) {
		this.peaks = peaks;
	}

	@Operation(operationId = "listDemandPrompts",
			summary = "Peak hours of today and tomorrow that lack seats and at which the driver is free, at most 3")
	@GetMapping
	List<DemandPrompt> prompts() {
		return peaks.prompts(CurrentUser.id());
	}

}
