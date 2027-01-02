package com.condoride.api.ride.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.ride.application.RideTypes.ScheduleStatus;
import io.swagger.v3.oas.annotations.media.Schema;

/** What a driver sees of their rides and schedules (API specification §2.5, §3.10). */
public final class RideViews {

	private RideViews() {
	}

	/** An estimate, never a promise: fares are priced again when a passenger books. */
	@Schema(name = "RideEstimate")
	public record Estimate(List<RideStop> stops, Instant arrivalAt, Money farePerSeatFullRoute,
			List<SectionFare> sections, FullOccupancy fullOccupancy) {
	}

	/**
	 * @param pickup whether this ride collects here; both flags are false where it passes without serving the stop
	 * @param arrivedAt when the vehicle got there, {@code departedAt} when it left: only while and after the ride runs
	 */
	@Schema(name = "RideStop")
	public record RideStop(int seq, UUID placeId, String nameEn, String nameAm, Instant plannedArrivalAt,
			Instant plannedDepartureAt, boolean pickup, boolean dropoff,
			@Schema(types = { "string", "null" }, format = "date-time") Instant arrivedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant departedAt) {
	}

	/** One bookable section: from a pickup to a later drop-off of this ride. */
	@Schema(name = "RideSectionFare")
	public record SectionFare(UUID fromPlaceId, UUID toPlaceId, Money farePerSeat) {
	}

	/** Every offered seat taken over the whole route. */
	@Schema(name = "RideFullOccupancy")
	public record FullOccupancy(Money passengerFares, Money commission, Money driverNet) {
	}

	@Schema(name = "RideRoute")
	public record RideRoute(UUID id, String code, String nameEn, String nameAm,
			@Schema(allowableValues = { "OUTBOUND", "RETURN", "OTHER" }) String directionType) {

		static RideRoute of(Route route) {
			return new RideRoute(route.id(), route.code(), route.nameEn(), route.nameAm(), route.directionType());
		}

	}

	@Schema(name = "RideVehicle")
	public record RideVehicle(UUID id, String categoryCode, String make, String model, String plate) {

		static RideVehicle of(VehicleView vehicle) {
			return new RideVehicle(vehicle.id(), vehicle.categoryCode(), vehicle.make(), vehicle.model(),
					vehicle.plateCode() + " " + vehicle.plateRegion() + " " + vehicle.plateNumber());
		}

	}

	/** The section between two consecutive stops and its seats. */
	@Schema(name = "RideSegment")
	public record RideSegment(int seq, int startSeq, int endSeq, int capacitySeats, int seatsReserved) {
	}

	/**
	 * @param seatsBooked the most seats taken at the same time, on any segment
	 * @param farePerSeatFullRoute as it was when the ride was published
	 * @param cancelReason the driver's words, DRIVER_SUSPENDED or DRIVER_DEACTIVATED; for a ride that is NOT_OPERATED
	 * MINIMUM_NOT_REACHED or NOT_STARTED
	 * @param operateAnyway CONDITIONAL only: the driver has decided to operate whatever the minimum says
	 * @param canReady whether boarding may be opened now, {@code canStart} whether the ride may be started: by time and
	 * status only, starting can still fail because of passengers or documents
	 */
	@Schema(name = "DriverRide")
	public record DriverRide(UUID id, RideStatus status, RideRoute route, UUID routeVersionId, RideVehicle vehicle,
			Instant departureAt, Instant arrivalAt, Instant bookingCutoffAt, int seatsTotal, int seatsBooked,
			List<RideStop> stops, List<RideSegment> segments, List<PaymentMethod> paymentMethods,
			boolean enRouteBookingEnabled, boolean blockPickupEnabled, DepartureCommitment departureCommitment,
			@Schema(types = { "integer", "null" }) Integer minimumPassengers,
			@Schema(nullable = true) Money minimumJourneyRevenue,
			@Schema(types = { "string", "null" }, format = "date-time") Instant conditionalDeadlineAt,
			Money farePerSeatFullRoute, @Schema(types = { "string", "null" }, format = "uuid") UUID scheduleId,
			@Schema(types = { "string", "null" }, format = "date") LocalDate occurrenceDate, Instant publishedAt,
			@Schema(types = { "string", "null" }) String cancelReason,
			@Schema(types = { "string", "null" }, format = "date-time") Instant startedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant completedAt,
			@Schema(types = { "boolean", "null" }) Boolean operateAnyway, boolean canReady, boolean canStart) {
	}

	/**
	 * @param daysOfWeek ISO weekdays, Monday = 1
	 * @param departureTime {@code HH:mm} in Addis Ababa
	 * @param nextRides rides already published for the coming days, cancelled ones included
	 * @param lastSkipReason error code of the first coming day that could not be published in the latest round
	 */
	@Schema(name = "RecurringSchedule")
	public record Schedule(UUID id, ScheduleStatus status, RideRoute route, UUID routeVersionId, RideVehicle vehicle,
			List<Integer> daysOfWeek, String departureTime, int seatsOffered, List<PaymentMethod> paymentMethods,
			boolean enRouteBookingEnabled, boolean blockPickupEnabled, int bookingCutoffMinutes, LocalDate validFrom,
			@Schema(types = { "string", "null" }, format = "date") LocalDate validUntil,
			@Schema(types = { "string", "null" }, format = "uuid") UUID pairedScheduleId, List<NextRide> nextRides,
			@Schema(types = { "string", "null" }) String lastSkipReason) {
	}

	/** What the platform has switched on. {@code cash} only asks the driver, who decides for each trip. */
	@Schema(name = "PaymentWays")
	public record PaymentWays(boolean online, boolean cash) {
	}

	@Schema(name = "RecurringScheduleRide")
	public record NextRide(UUID rideId, Instant departureAt, RideStatus status) {
	}

	@Schema(name = "NewRecurringScheduleResult")
	public record SchedulePair(Schedule schedule, @Schema(nullable = true) Schedule returnSchedule) {
	}

}
