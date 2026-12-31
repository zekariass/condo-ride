package com.condoride.api.demand.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BlockPickups;
import com.condoride.api.booking.application.BookingViews.EnRoute;
import com.condoride.api.booking.application.CancellationTerms;
import com.condoride.api.demand.application.SearchCommands.Tab;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.geo.application.LineGeometry;
import com.condoride.api.geo.application.RouteCatalog.Route;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideStatus;
import com.condoride.api.ride.application.RideTypes.DepartureCommitment;
import com.condoride.api.ride.application.RideTypes.PaymentMethod;
import com.condoride.api.safety.application.Ratings;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What a passenger sees of rides before booking (API specification §2.2, §2.3, §3.2). Of the driver only the first
 * name, of the plate only its outline: never an id, a phone number, the last name or the whole plate.
 */
public final class DiscoveryViews {

	private DiscoveryViews() {
	}

	/** @param rideCount rides of the whole search that can still be booked, on this page or another */
	@Schema(name = "RideSearchPage")
	public record SearchPage(UUID searchId, int rideCount, List<RideResult> items, @Schema(nullable = true) EmptyState emptyState,
			@Schema(types = { "string", "null" }) String nextCursor) {
	}

	/** @param actions what may help, best first */
	@Schema(name = "RideSearchEmptyState")
	public record EmptyState(@Schema(allowableValues = "NO_MATCH") String code, List<EmptyAction> actions) {
	}

	@Schema(name = "RideSearchEmptyAction")
	public enum EmptyAction {

		/** Only when both ends of the search are places. */
		CREATE_ROUTE_ALERT, WIDEN_WINDOW, INCREASE_WALK

	}

	/**
	 * One ride on the best pickup and drop-off for the search.
	 *
	 * @param seatsTotal what the driver offers
	 * @param seatsAvailable on the whole section from pickup to drop-off
	 * @param total for the seats asked for
	 * @param conditionalDeparture for CONDITIONAL departures that have not started; show it before booking
	 * @param enRoute only for EN_ROUTE_RIDE; booking it asks the driver, who has to accept
	 * @param position roughly where the vehicle is, exactly when there is {@code enRoute}
	 * @param waitMinutes how long the driver waits at the stop
	 * @param score 0…1, only for comparing the results of one search; only in smart search, like {@code tradeOffs}
	 * @param reasons PICKUP_IN_WINDOW, ARRIVES_IN_WINDOW, WALK_&lt;metres&gt;M, CHEAPEST, FILLS_MINIMUM, and in smart
	 * search BEST_MATCH and RELIABLE_DRIVER; ignore others
	 * @param tradeOffs at most 3, the most important first (API specification §3.3); ignore unknown ones
	 */
	@Schema(name = "RideResult")
	public record RideResult(CandidateType candidateType, UUID rideId,
			ResultRoute route, ResultStop pickup, ResultStop dropoff, ResultVehicle vehicle, ResultDriver driver,
			int seatsTotal, int seatsAvailable, Money farePerSeat, Money total, List<PaymentMethod> paymentMethods,
			DepartureCommitment departureCommitment, @Schema(nullable = true) ConditionalDeparture conditionalDeparture,
			@Schema(nullable = true) EnRoute enRoute, @Schema(nullable = true) LatLng position, int waitMinutes,
			List<Tab> tabs, @Schema(types = { "number", "null" }) Double score, List<String> reasons,
			@Schema(types = { "array", "null" }) List<String> tradeOffs) {
	}

	@Schema(name = "RideCandidateType", enumAsRef = true)
	public enum CandidateType {

		PUBLISHED_RIDE,
		/** Under way: a passenger can ask to join it. */
		EN_ROUTE_RIDE

	}

	@Schema(name = "RideResultRoute")
	public record ResultRoute(UUID id, String code, String nameEn, String nameAm,
			@Schema(allowableValues = { "OUTBOUND", "RETURN", "OTHER" }) String directionType) {

		static ResultRoute of(Route route) {
			return new ResultRoute(route.id(), route.code(), route.nameEn(), route.nameAm(), route.directionType());
		}

	}

	/**
	 * @param walkMeters approximate: straight line × 1.3; only in search results
	 * @param at planned departure from the pickup, planned arrival at the drop-off; for EN_ROUTE_RIDE the estimates
	 */
	@Schema(name = "RideResultStop")
	public record ResultStop(int seq, UUID placeId, String nameEn, String nameAm, LatLng location,
			@Schema(types = { "integer", "null" }) Integer walkMeters, Instant at) {
	}

	@Schema(name = "RideResultVehicle")
	public record ResultVehicle(String categoryCode, String make, String model, String colourEn,
			@Schema(types = { "string", "null" }) String colourAm,
			@Schema(example = "3-AA••••7") String plateMasked) {
	}

	/**
	 * @param rating average stars with one decimal; absent with fewer than 5 ratings
	 * @param ratingCount how many ratings that average comes from; absent with it
	 */
	@Schema(name = "RideResultDriver")
	public record ResultDriver(String firstName,
			@Schema(types = { "string", "null" }, format = "uuid", description = "Of GET /v1/driver-photos/{photoId}; absent without a photo") UUID photoId,
			boolean verified,
			@Schema(types = { "number", "null" }) Double rating,
			@Schema(types = { "integer", "null" }, description = "How many ratings the average comes from; those of today count from tomorrow on") Integer ratingCount) {

		/** @param shown {@code null} while there are too few */
		static ResultDriver of(String firstName, UUID photoId, boolean verified, Ratings.Shown shown) {
			return new ResultDriver(firstName, photoId, verified, shown == null ? null : shown.average(),
					shown == null ? null : shown.count());
		}

	}

	/** The ride only departs when its minimum is reached by {@code decisionDeadlineAt}. */
	@Schema(name = "RideConditionalDeparture")
	public record ConditionalDeparture(@Schema(types = { "integer", "null" }) Integer minimumPassengers,
			@Schema(nullable = true) Money minimumJourneyRevenue, Instant decisionDeadlineAt, int confirmedPassengers,
			Money committedRevenue) {
	}

	/**
	 * {@link RideResult} for the chosen section, plus the whole ride.
	 *
	 * @param notBookableReason present exactly when {@code bookable} is false
	 * @param needsDriverApproval whether booking now asks the driver instead of confirming at once
	 * @param position roughly where the vehicle is, only while the ride can be joined on its way
	 * @param geometry the line of the whole route
	 * @param repeatable the ride belongs to an active schedule of another driver that the caller does not repeat yet
	 * @param blockPickup present while the driver can collect the caller at their block instead of at the stop
	 */
	@Schema(name = "RideDetails")
	public record RideDetails(CandidateType candidateType, UUID rideId,
			ResultRoute route, ResultStop pickup, ResultStop dropoff, ResultVehicle vehicle, ResultDriver driver,
			int seatsTotal, int seatsAvailable, Money farePerSeat, Money total, List<PaymentMethod> paymentMethods,
			DepartureCommitment departureCommitment, @Schema(nullable = true) ConditionalDeparture conditionalDeparture,
			@Schema(nullable = true) EnRoute enRoute, int waitMinutes, List<Tab> tabs, List<String> reasons, RideStatus status,
			boolean bookable, @Schema(types = { "string", "null" }) NotBookableReason notBookableReason,
			boolean needsDriverApproval, @Schema(nullable = true) LatLng position, Instant bookingCutoffAt,
			List<PassengerStop> stops, LineGeometry geometry, CancellationPolicy cancellationPolicy,
			boolean repeatable, @Schema(nullable = true) BlockPickupOffer blockPickup) {
	}

	/**
	 * @param surcharge once per booking, on top of the fare
	 * @param maxDistanceMetres from the pickup stop, as the crow flies
	 * @param minutesBefore the stop's time the driver comes to the block
	 */
	@Schema(name = "BlockPickupOffer")
	public record BlockPickupOffer(Money surcharge, int maxDistanceMetres, int minutesBefore) {

		static BlockPickupOffer of(BlockPickups.Terms terms) {
			return terms == null ? null
					: new BlockPickupOffer(terms.surcharge(), terms.maxDistanceMetres(), (int) terms.detour().toMinutes());
		}

	}

	public enum NotBookableReason {

		CUTOFF_PASSED, FULL, NOT_AVAILABLE, OWN_RIDE,
		/** The driver owes too much commission to take cash, and the ride accepts nothing else. */
		CASH_NOT_AVAILABLE,
		/** On its way: the pickup is passed or too close, or the position of the vehicle is unknown. */
		NOT_REACHABLE,
		/** On its way: the caller has a booking on it, or asked to join it before. */
		ALREADY_ASKED

	}

	/** @param cashFree cancelling a cash booking never costs anything */
	@Schema(name = "RideCancellationPolicy")
	public record CancellationPolicy(int freeUntilMinutes, int feePercent, boolean cashFree) {

		static CancellationPolicy of(CancellationTerms.Terms terms) {
			return new CancellationPolicy(terms.freeUntilMinutes(), terms.feePercent(), terms.cashFree());
		}

	}

	/**
	 * @param pickup whether this ride collects here; both flags are false where it passes without serving the stop
	 * @param seatsFreeFromHere on the way to the next stop; absent at the last one
	 */
	@Schema(name = "PassengerRideStop")
	public record PassengerStop(int seq, UUID placeId, String nameEn, String nameAm, LatLng location,
			@Schema(types = { "string", "null" }) String instructionsEn,
			@Schema(types = { "string", "null" }) String instructionsAm, Instant plannedArrivalAt,
			Instant plannedDepartureAt, boolean pickup, boolean dropoff,
			@Schema(types = { "integer", "null" }) Integer seatsFreeFromHere) {
	}

	/**
	 * One card on Home. The section is from the ride's first pickup to its last drop-off; for a ride on its way from the
	 * next stop where the caller can join it, as far as there is a seat.
	 *
	 * @param pickup like {@code dropoff} with the planned time, or the estimate for a ride on its way
	 * @param seatsTotal what the driver offers
	 * @param seatsAvailable on that section; 0 when only shorter sections still have seats
	 * @param farePerSeat for that section
	 * @param onTheWay started, and the caller can ask to join it: exactly then there are {@code enRoute} and
	 * {@code position}
	 * @param position roughly where the vehicle is
	 */
	@Schema(name = "RouteDeparture")
	public record Departure(UUID rideId, Instant departureAt, ResultStop pickup, ResultStop dropoff,
			ResultVehicle vehicle, ResultDriver driver, int seatsTotal, int seatsAvailable, Money farePerSeat,
			DepartureCommitment departureCommitment, boolean onTheWay, @Schema(nullable = true) EnRoute enRoute,
			@Schema(nullable = true) LatLng position) {
	}

}
