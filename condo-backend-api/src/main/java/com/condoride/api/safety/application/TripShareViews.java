package com.condoride.api.safety.application;

import java.time.Instant;
import java.util.UUID;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.ride.application.LiveViews.LivePosition;
import io.swagger.v3.oas.annotations.media.Schema;

/** Links to follow a trip, and what they show (API specification §2.4, §2.7). */
public final class TripShareViews {

	private TripShareViews() {
	}

	/** @param url returned once: only a hash of it is stored */
	@Schema(name = "NewShareLink")
	public record NewShareLink(UUID id, String url, Instant expiresAt) {

		/** Never print the link: whoever has it can follow the trip. */
		@Override
		public String toString() {
			return "NewShareLink[id=" + id + "]";
		}

	}

	@Schema(name = "TripSharing")
	public record TripSharing(@Schema(description = "Links that work now") int activeLinks) {
	}

	@Schema(name = "SharedTripState")
	public enum State {

		/** Waits for the vehicle at the pickup. */
		WAITING,
		/** In the vehicle; for a driver: on the way. */
		ON_BOARD, ARRIVED,
		/** Cancelled, or the passenger did not travel. */
		ENDED

	}

	/**
	 * Everything but {@code state}, {@code name}, {@code endedAt} and {@code serverTime} is absent once the trip is over,
	 * unless somebody who called for help still waits for it.
	 *
	 * @param name first name of who shares the trip
	 * @param driverSharing the driver shares the ride, not a passenger
	 */
	@Schema(name = "SharedTrip")
	public record SharedTrip(State state, String name, boolean driverSharing,
			@Schema(types = { "string", "null" }, format = "date-time") Instant endedAt,
			@Schema(nullable = true) SharedTripDetails details, @Schema(nullable = true) SharedHelp help,
			Instant serverTime) {
	}

	/** @param position of the vehicle, only while the ride is under way */
	@Schema(name = "SharedTripDetails")
	public record SharedTripDetails(String driverFirstName, SharedVehicle vehicle, String routeNameEn,
			String routeNameAm, SharedStop from, SharedStop to, @Schema(nullable = true) LivePosition position) {
	}

	/** With the plate: it is what somebody needs to find the vehicle or to tell the police. */
	@Schema(name = "SharedVehicle")
	public record SharedVehicle(@Schema(types = { "string", "null" }) String make,
			@Schema(types = { "string", "null" }) String model, @Schema(types = { "string", "null" }) String colourEn,
			@Schema(types = { "string", "null" }) String colourAm, String plate) {
	}

	/**
	 * @param at planned
	 * @param expectedAt when the vehicle gets there, or did; absent while nothing is known
	 */
	@Schema(name = "SharedStop")
	public record SharedStop(String nameEn, String nameAm, LatLng location, Instant at,
			@Schema(types = { "string", "null" }, format = "date-time") Instant expectedAt) {
	}

	/**
	 * Only on links that trusted contacts got with a call for help.
	 *
	 * @param safeAt they said that they are safe
	 * @param location of their phone, not of the vehicle
	 */
	@Schema(name = "SharedHelp")
	public record SharedHelp(Instant calledAt, @Schema(types = { "string", "null" }, format = "date-time") Instant safeAt,
			@Schema(nullable = true) LatLng location,
			@Schema(types = { "string", "null" }, format = "date-time") Instant locationAt) {
	}

}
