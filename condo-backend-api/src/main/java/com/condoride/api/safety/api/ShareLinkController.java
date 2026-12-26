package com.condoride.api.safety.api;

import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.safety.application.ShareLinks;
import com.condoride.api.safety.application.TripShareViews.NewShareLink;
import com.condoride.api.safety.application.TripShareViews.TripSharing;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Links to follow one of my trips (API specification §2.4). */
@Tag(name = "Safety")
@RestController
@RequestMapping("/v1/bookings/{id}/share-links")
@PreAuthorize("hasRole('PASSENGER')")
class ShareLinkController {

	private final ShareLinks links;

	ShareLinkController(ShareLinks links) {
		this.links = links;
	}

	/** Without an idempotency key: the stored answer would hold the link in clear. A repeat makes another link. */
	@Operation(operationId = "createShareLink",
			summary = "A web page that shows my trip to whoever has the link, until the trip is over; the link is returned once")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	ResponseEntity<NewShareLink> create(@PathVariable UUID id) {
		return ResponseEntity.status(HttpStatus.CREATED)
			.cacheControl(CacheControl.noStore())
			.body(links.create(CurrentUser.id(), id));
	}

	@Operation(operationId = "getTripSharing", summary = "How many links of my trip work now")
	@GetMapping
	TripSharing sharing(@PathVariable UUID id) {
		return links.sharing(CurrentUser.id(), id);
	}

	@Operation(operationId = "stopTripSharing", summary = "Every link of my trip stops working at once")
	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void stop(@PathVariable UUID id) {
		links.stop(CurrentUser.id(), id);
	}

}
