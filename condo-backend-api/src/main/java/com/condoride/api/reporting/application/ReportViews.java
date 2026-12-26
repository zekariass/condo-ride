package com.condoride.api.reporting.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.money.Money;
import io.swagger.v3.oas.annotations.media.Schema;

/** Reports for operations: only numbers, never who travelled (product requirements §22, §23 AC-26). */
public final class ReportViews {

	private ReportViews() {
	}

	/** Which trips a report counts, by their planned departure in Addis Ababa. */
	@Schema(name = "ReportTime")
	public enum ReportTime {

		ALL, PEAK, OFF_PEAK

	}

	/** Days of the planned departure in Addis Ababa, both included. {@code before} is the same number of days before. */
	@Schema(name = "RouteReport")
	public record RouteReport(LocalDate from, LocalDate to, LocalDate beforeFrom, LocalDate beforeTo, Figures total,
			@Schema(description = "While the last day is running, only trips up to the same time of the day") Figures before,
			List<ReportDay> days, @Schema(
					description = "Always OUTBOUND and RETURN; OTHER only when it has something") List<DirectionFigures> directions,
			@Schema(description = "Routes with trips or with people who looked for one, by code") List<RouteFigures> routes) {
	}

	/**
	 * Trips that were called off count only as {@code tripsCalledOff} and with their cancelled bookings. A percentage is
	 * {@code null} when there is nothing to divide by.
	 */
	@Schema(name = "ReportFigures")
	public record Figures(@Schema(description = "Published and not called off") int trips, int tripsCompleted,
			int tripsCalledOff, @Schema(description = "One per seat") int passengers,
			@Schema(description = "Of the passengers, those who got in after the trip had started") int joinedOnTheWay,
			@Schema(description = "Seats of passengers who did not come") int noShows, int bookingsCancelled,
			int seatsOffered, @Schema(description = "On the fullest section of each trip") int seatsFree,
			@Schema(types = { "integer", "null" },
					description = "Of all seats over the whole way, the part that was booked") Integer seatFillPercent,
			@Schema(types = { "integer", "null" }) Integer onTimePercent,
			@Schema(description = "What the passengers' seats cost") Money fares,
			@Schema(nullable = true, description = "Of a seat") Money averageFare,
			@Schema(description = "Of settled trips, after free journeys") Money commission,
			@Schema(description = "Of settled trips: fares received less commission") Money driverEarnings,
			@Schema(types = { "integer", "null" },
					description = "Null for days whose searches are not kept any more") Integer peopleLooking,
			@Schema(types = { "integer", "null" },
					description = "Of them, those who found no ride at all on some day") Integer peopleFoundNone) {
	}

	@Schema(name = "ReportDay")
	public record ReportDay(LocalDate date, int trips, int passengers) {
	}

	@Schema(name = "ReportDirection")
	public record DirectionFigures(@Schema(allowableValues = { "OUTBOUND", "RETURN", "OTHER" }) String direction,
			Figures figures) {
	}

	@Schema(name = "ReportRoute")
	public record RouteFigures(UUID routeId, String code, String nameEn, String nameAm,
			@Schema(allowableValues = { "OUTBOUND", "RETURN", "OTHER" }) String direction, Figures figures) {
	}

	/** Today, compared with the same weekday last week at the same time of the day. */
	@Schema(name = "DashboardOverview")
	public record Overview(Instant at, LocalDate date, LocalDate comparedWith, Moment now, Moment before) {
	}

	/** How a day stood at one moment. */
	@Schema(name = "DashboardMoment")
	public record Moment(@Schema(description = "Trips on the way") int onTheWay,
			@Schema(description = "For trips of the whole day") int seatsBooked, Money faresBooked,
			@Schema(types = { "integer", "null" }, description = "Of trips that should have left") Integer seatFillPercent,
			@Schema(types = { "integer", "null" }, description = "Of trips that should have left") Integer onTimePercent) {
	}

	@Schema(name = "DashboardHours")
	public record Hours(LocalDate date, @Schema(description = "05:00 to 21:59 at least") List<Hour> hours) {
	}

	/** @param hour 0–23 of the planned departure in Addis Ababa */
	@Schema(name = "DashboardHour")
	public record Hour(int hour, int trips,
			@Schema(description = "On the fullest section of each trip") int seatsTaken, int seatsFree,
			@Schema(description = "At least half of the active routes have peak hours then") boolean peak) {
	}

}
