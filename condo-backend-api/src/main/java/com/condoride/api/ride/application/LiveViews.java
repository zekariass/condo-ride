package com.condoride.api.ride.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.geo.application.LatLng;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideViews.RideRoute;
import com.condoride.api.ride.application.RideViews.RideVehicle;
import io.swagger.v3.oas.annotations.media.Schema;

/** A ride on its way as passengers, its driver and operations see it (API specification §2.3, §2.9.6). */
public final class LiveViews {

	private LiveViews() {
	}

	/**
	 * @param stops every stop in order; empty once the ride has ended
	 * @param waitMinutes how long the driver waits at a stop for missing passengers
	 */
	@Schema(name = "RideLive")
	public record RideLive(UUID rideId, RideStatus status,
			@Schema(types = { "string", "null" }, format = "date-time") Instant startedAt,
			@Schema(nullable = true) LivePosition position, List<LiveStop> stops, int waitMinutes,
			Instant serverTime) {
	}

	/** @param stale too old to tell what the vehicle can still reach */
	@Schema(name = "LivePosition")
	public record LivePosition(double lat, double lng, @Schema(types = { "integer", "null" }) Integer headingDeg,
			Instant recordedAt, boolean stale) {

		/** {@code null} for {@code null}. */
		public static LivePosition of(RideRuns.Position position) {
			return position == null ? null : new LivePosition(position.lat(), position.lng(), position.headingDeg(),
					position.recordedAt(), position.stale());
		}

	}

	/**
	 * @param eta absent once the vehicle is there or has passed
	 * @param approximate the ETA is the planned time or comes from straight lines
	 * @param waitsUntil until when the driver waits for missing passengers; absent until the vehicle arrives
	 */
	@Schema(name = "LiveStop")
	public record LiveStop(int seq, UUID placeId, String nameEn, String nameAm, LatLng location, Instant plannedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant eta, boolean approximate,
			@Schema(types = { "string", "null" }, format = "date-time") Instant arrivedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant departedAt, boolean passed,
			@Schema(types = { "string", "null" }, format = "date-time") Instant waitsUntil) {
	}

	/** Nothing about passengers but how many seats they take. */
	@Schema(name = "AdminRide")
	public record AdminRide(UUID id, RideStatus status, RideRoute route, AdminRideDriver driver, RideVehicle vehicle,
			Instant departureAt, Instant arrivalAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant startedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant completedAt, int seatsTotal,
			int seatsBooked, DepartureCommitment departureCommitment, boolean enRouteBookingEnabled) {
	}

	@Schema(name = "AdminRideDriver")
	public record AdminRideDriver(UUID id, String firstName) {
	}

	@Schema(name = "AdminLiveRides")
	public record AdminLiveRides(List<AdminLiveRide> items, Instant serverTime) {
	}

	/**
	 * @param nextStop the first stop that is not passed; absent when all are
	 * @param delayMinutes at the next stop against the plan, 0 when on time or early
	 * @param attention the most urgent one
	 */
	@Schema(name = "AdminLiveRide")
	public record AdminLiveRide(AdminRide ride, @Schema(nullable = true) LivePosition position,
			@Schema(nullable = true) LiveStop nextStop, int delayMinutes,
			@Schema(types = { "string", "null" }) Attention attention) {
	}

	@Schema(name = "RideAttention")
	public enum Attention {

		/** In progress long after the planned arrival. */
		OVERDUE,
		/** Departure time passed, not started. */
		LATE_START,
		/** Under way, and no position for minutes. */
		STALE_POSITION

	}

}
