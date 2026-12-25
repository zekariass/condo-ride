package com.condoride.api.safety.application;

import java.time.Instant;
import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Rating the driver of a completed trip (API specification §2.4). */
public final class RatingTypes {

	private RatingTypes() {
	}

	@Schema(name = "RatingTag")
	public enum Tag {

		ON_TIME, SAFE_DRIVING, CLEAN_CAR, FRIENDLY, LATE, UNSAFE_DRIVING, DIRTY_CAR, RUDE

	}

	@Schema(name = "NewRating")
	public record NewRating(@NotNull @Min(1) @Max(5) Integer stars,
			@Schema(types = { "array", "null" }) @Size(max = 4) List<@NotNull Tag> tags,
			@Schema(types = { "string", "null" }) @Size(max = 500) String comment) {

		/** The comment is private to the passenger and operations, so it stays out of logs too. */
		@Override
		public String toString() {
			return "NewRating[stars=" + stars + "]";
		}

	}

	@Schema(name = "Rating")
	public record Rating(int stars, List<Tag> tags, @Schema(types = { "string", "null" }) String comment,
			Instant createdAt) {

		@Override
		public String toString() {
			return "Rating[stars=" + stars + "]";
		}

	}

}
