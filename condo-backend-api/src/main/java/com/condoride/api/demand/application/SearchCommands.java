package com.condoride.api.demand.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** The requests of Browse and Smart search (API specification §3.1–§3.3). */
public final class SearchCommands {

	/** Metres. */
	public static final int MAX_WALK = 2000;

	private static final String SORT = "Default BEST_MATCH; rides that are equal in it stay in that order";

	private SearchCommands() {
	}

	@Schema(name = "RideSearchRequest")
	public record SearchRequest(@NotNull @Valid Criteria criteria,
			@Schema(types = { "string", "null" }, description = "Absent: every ride that fits") Tab tab,
			@Schema(types = { "string", "null" }, description = SORT) Sort sort,
			@Schema(types = { "integer", "null" }, description = "Default 20") @Min(1) @Max(50) Integer limit,
			@Schema(types = { "string", "null" },
					description = "nextCursor of the previous page; send the same criteria, tab and sort with it") String cursor) {
	}

	@Schema(name = "SmartSearchRequest")
	public record SmartSearchRequest(@NotNull @Valid Criteria criteria,
			@Schema(types = { "string", "null" }, description = SORT) Sort sort,
			@Schema(types = { "integer", "null" }, description = "Default 20") @Min(1) @Max(50) Integer limit,
			@Schema(types = { "string", "null" },
					description = "nextCursor of the previous page; send the same criteria and sort with it") String cursor) {
	}

	@Schema(name = "RideSearchCriteria")
	public record Criteria(@NotNull @Valid Spot origin, @NotNull @Valid Spot destination,
			@Schema(nullable = true, description = "Default: from now to the end of tomorrow in Addis Ababa") @Valid Window window,
			@NotNull @Min(1) @Max(60) Integer seats,
			@Schema(types = { "string", "null" }, description = "Category code; absent for any") @Size(
					max = 32) String vehicleCategory,
			@Schema(nullable = true) Money maxFarePerSeat,
			@Schema(types = { "integer", "null" }, description = "To the pickup and from the drop-off; default 500") @Min(0) @Max(MAX_WALK) Integer maxWalkMeters,
			@Schema(types = { "string", "null" }, description = "Default ANY") PaymentPreference paymentPreference) {
	}

	/** Exactly one of the two. A place also finds the stops within walking distance of it. */
	@Schema(name = "RideSearchSpot")
	public record Spot(@Schema(types = { "string", "null" }, format = "uuid") UUID placeId,
			@Schema(nullable = true) @Valid LatLng point) {
	}

	/** Both ends included; at most 7 days long. */
	@Schema(name = "RideSearchWindow")
	public record Window(@NotNull Instant start, @NotNull Instant end,
			@Schema(types = { "string", "null" }, description = "Default LEAVE_AFTER") Semantics semantics) {
	}

	/**
	 * The window is about the pickup time, except for ARRIVE_BY: the time at the drop-off. For rides on their way these
	 * are the estimates.
	 */
	public enum Semantics {

		LEAVE_AFTER, ARRIVE_BY, AROUND

	}

	/** Views of the results (product requirements §10.4). ON_THE_WAY: started rides that can still be joined. */
	@Schema(name = "RideSearchTab", enumAsRef = true)
	public enum Tab {

		NEW, SCHEDULED, DEPARTING_SOON, ON_THE_WAY, AVAILABLE_SEATS

	}

	/** TOP_RATED: by the average that passengers see; drivers without one come last. MOST_SEATS: free on the section. */
	@Schema(name = "RideSearchSort", enumAsRef = true)
	public enum Sort {

		BEST_MATCH, EARLIEST, CHEAPEST, TOP_RATED, MOST_SEATS

	}

	public enum PaymentPreference {

		CASH, ANY

	}

}
