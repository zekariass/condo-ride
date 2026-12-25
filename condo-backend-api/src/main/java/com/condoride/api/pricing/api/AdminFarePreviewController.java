package com.condoride.api.pricing.api;

import com.condoride.api.pricing.application.FarePreviews;
import com.condoride.api.pricing.application.PricingCommands.PreviewRequest;
import com.condoride.api.pricing.application.PricingViews.FarePreview;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Fare preview for the routes editor and approvers (API specification §2.9.5). */
@Tag(name = "Admin: pricing")
@RestController
@RequestMapping("/admin/v1/fares")
class AdminFarePreviewController {

	private final FarePreviews previews;

	AdminFarePreviewController(FarePreviews previews) {
		this.previews = previews;
	}

	@Operation(operationId = "adminPreviewFares",
			summary = "Fare of every bookable section of a route for one seat, optionally with drafts; stores nothing")
	@PostMapping("/preview")
	@PreAuthorize(PricingRoles.READ)
	FarePreview preview(@Valid @RequestBody PreviewRequest request) {
		return previews.preview(request);
	}

}
