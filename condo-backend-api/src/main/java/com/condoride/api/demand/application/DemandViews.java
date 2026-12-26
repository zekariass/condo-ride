package com.condoride.api.demand.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.demand.application.DiscoveryViews.ResultRoute;
import com.condoride.api.demand.application.DiscoveryViews.RideResult;
import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;

/** Demand in peak hours as passengers, drivers and operations see it (API specification §3.16). Never who it is. */
public final class DemandViews {

	private DemandViews() {
	}

	/** @param next the peak window going on, or the next one until the end of tomorrow; absent without one */
	@Schema(name = "RoutePeak")
	public record RoutePeak(@Schema(nullable = true) PeakWindow next) {
	}

	/** @param peopleLooking others who still need a ride then; absent while there are only a few */
	@Schema(name = "PeakWindow")
	public record PeakWindow(Instant start, Instant end,
			@Schema(types = { "integer", "null" }) Integer peopleLooking) {
	}

	/** @param offer absent when there is nothing to offer */
	@Schema(name = "UsualRide")
	public record UsualRide(@Schema(nullable = true) UsualRideOffer offer) {
	}

	/**
	 * @param ride on the next day that fits, with the fare of now
	 * @param seats as many as last time
	 * @param lastRodeAt planned pickup of the ride it repeats
	 */
	@Schema(name = "UsualRideOffer")
	public record UsualRideOffer(RideResult ride, int seats, Instant lastRodeAt) {
	}

	/**
	 * More people need a ride than there are free seats.
	 *
	 * @param peopleWaiting without a booking at that time
	 * @param suggestedDepartureAt a time in the window at which a trip can still be published
	 * @param estimate absent when the route has no fare for the vehicle
	 */
	@Schema(name = "DemandPrompt")
	public record DemandPrompt(ResultRoute route, Instant start, Instant end, int peopleWaiting, int seatsShort,
			Instant suggestedDepartureAt, @Schema(nullable = true) EarningsEstimate estimate) {
	}

	/** @param driverNet the fares of this many riders over the whole route, less commission: an estimate, no promise */
	@Schema(name = "DemandEarningsEstimate")
	public record EarningsEstimate(int riders, Money driverNet) {
	}

	/**
	 * The other totals are over {@code items}.
	 *
	 * @param peopleWaiting each person once, although somebody who fits several routes or windows is in each of them
	 */
	@Schema(name = "PeakDemandReport")
	public record PeakReport(LocalDate date, int peopleWaiting, int seatsOffered, int seatsFree, int trips,
			int shortWindows, List<PeakRow> items) {
	}

	/**
	 * @param seatsWanted by the people waiting
	 * @param seatsFree on the fullest section of each trip
	 * @param seatsShort {@code seatsWanted - seatsFree}, at least 0
	 */
	@Schema(name = "PeakDemandRow")
	public record PeakRow(ResultRoute route, Instant start, Instant end, int peopleWaiting, int seatsWanted, int trips,
			int seatsOffered, int seatsFree, int seatsShort) {
	}

	/**
	 * @param alerts ways with route alerts that no ride of the next 7 days suits, most people first
	 * @param searches ways that were searched in the last 30 days and that no route joins, most people first
	 */
	@Schema(name = "UnmetDemand")
	public record UnmetDemand(List<UnmetWay> alerts, List<UnservedWay> searches) {
	}

	@Schema(name = "DemandPlace")
	public record WayEnd(UUID placeId, String nameEn, String nameAm) {
	}

	/**
	 * @param daysOfWeek every day that one of the alerts is for; bit 0 = Monday
	 * @param windowStart the earliest of the alerts, {@code HH:mm} in Addis Ababa; {@code windowEnd} the latest
	 * @param routes that go this way; empty when there is none yet
	 */
	@Schema(name = "UnmetAlerts")
	public record UnmetWay(WayEnd origin, WayEnd destination, int people, int seats, int daysOfWeek, String windowStart,
			String windowEnd, List<ResultRoute> routes) {
	}

	@Schema(name = "UnservedSearches")
	public record UnservedWay(WayEnd origin, WayEnd destination, int people, Instant lastSearchedAt) {
	}

}
