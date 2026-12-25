package com.condoride.api.safety.api;

import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.safety.application.RatingTypes.NewRating;
import com.condoride.api.safety.application.RatingTypes.Rating;
import com.condoride.api.safety.application.Ratings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Ratings of completed trips (API specification §2.4). */
@Tag(name = "Bookings")
@RestController
@RequestMapping("/v1/bookings/{id}/rating")
@PreAuthorize("hasRole('PASSENGER')")
class RatingController {

	private final Ratings ratings;

	RatingController(Ratings ratings) {
		this.ratings = ratings;
	}

	@Operation(operationId = "rateMyTrip",
			summary = "Rate the driver of a completed trip, once and within 7 days; the driver does not see who did")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	Rating rate(@PathVariable UUID id, @Valid @RequestBody NewRating request) {
		return ratings.rate(CurrentUser.id(), id, request);
	}

}
