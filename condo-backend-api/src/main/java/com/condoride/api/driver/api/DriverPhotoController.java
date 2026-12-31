package com.condoride.api.driver.api;

import java.time.Duration;
import java.util.UUID;

import com.condoride.api.driver.application.DriverPhotos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Tag(name = "Drivers")
class DriverPhotoController {

	/** A photo that is taken back stays on phones at most this long. A new photo has a new id. */
	private static final Duration KEPT = Duration.ofDays(1);

	private final DriverPhotos photos;

	DriverPhotoController(DriverPhotos photos) {
		this.photos = photos;
	}

	@Operation(operationId = "getDriverPhoto", summary = "A driver's photo as passengers see it: a small square JPEG")
	@ApiResponse(responseCode = "200", description = "The picture",
			content = @Content(mediaType = "image/jpeg", schema = @Schema(type = "string", format = "binary")))
	@GetMapping("/v1/driver-photos/{photoId}")
	ResponseEntity<byte[]> photo(@PathVariable UUID photoId) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.maxAge(KEPT).cachePrivate())
			.contentType(MediaType.IMAGE_JPEG)
			.body(photos.image(photoId));
	}

}
