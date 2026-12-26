package com.condoride.api.booking.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.BookingTypes.PaymentMethod;
import com.condoride.api.booking.application.BookingViews.BookingDriver;
import com.condoride.api.booking.application.BookingViews.BookingVehicle;
import com.condoride.api.booking.application.RepeatTypes.DayState;
import com.condoride.api.booking.application.RepeatTypes.EndReason;
import com.condoride.api.booking.application.RepeatTypes.MissReason;
import com.condoride.api.booking.application.RepeatTypes.PauseReason;
import com.condoride.api.booking.application.RepeatTypes.RepeatStatus;
import com.condoride.api.geo.application.LatLng;
import com.condoride.api.platform.money.Money;
import com.condoride.api.ride.application.RideViews.RideRoute;
import io.swagger.v3.oas.annotations.media.Schema;

/** What a passenger sees of repeating seat bookings (API specification §3.14). Prices are for all seats of one day. */
public final class RepeatViews {

	private RepeatViews() {
	}

	/**
	 * @param daysOfWeek bit 0 = Monday … bit 6 = Sunday, like {@code scheduleDays}: the days that can be chosen
	 * @param departureTime {@code HH:mm} in Addis Ababa: that of the schedule now
	 * @param payablePerDay the highest price of one of the chosen days
	 * @param days every day of the schedule, chosen or not
	 */
	@Schema(name = "RecurringSeatBookingPreview")
	public record Preview(UUID scheduleId, int scheduleDays, int daysOfWeek, String departureTime,
			@Schema(types = { "string", "null" }, format = "date") LocalDate validUntil, RideRoute route, RepeatStop pickup,
			RepeatStop dropoff, BookingVehicle vehicle, BookingDriver driver, int seats, Money payablePerDay,
			List<Day> days) {
	}

	/**
	 * @param departureTime what the passenger agreed to, like {@code agreedPayable} and the times of the stops
	 * @param validUntil the last day the passenger chose
	 * @param scheduleValidUntil the last day of the driver's schedule, which can be earlier
	 * @param proposal only while PAUSED, when it would not be as agreed any more
	 * @param days coming days of rides that exist; while PAUSED or ENDED only those still BOOKED
	 */
	@Schema(name = "RecurringSeatBooking")
	public record RecurringSeatBooking(UUID id, RepeatStatus status,
			@Schema(types = { "string", "null" }) PauseReason pauseReason,
			@Schema(types = { "string", "null" }) EndReason endReason, UUID scheduleId, int scheduleDays, int daysOfWeek,
			String departureTime, LocalDate validFrom,
			@Schema(types = { "string", "null" }, format = "date") LocalDate validUntil,
			@Schema(types = { "string", "null" }, format = "date") LocalDate scheduleValidUntil, RideRoute route,
			RepeatStop pickup,
			RepeatStop dropoff, BookingVehicle vehicle, BookingDriver driver, int seats, PaymentMethod paymentMethod,
			Money agreedPayable, @Schema(nullable = true) Proposal proposal, List<Day> days, Instant createdAt,
			int version) {
	}

	/** @param time {@code HH:mm} in Addis Ababa; absent when the route does not serve the stop any more */
	@Schema(name = "RecurringSeatBookingStop")
	public record RepeatStop(UUID placeId, String nameEn, String nameAm, LatLng location,
			@Schema(types = { "string", "null" }) String time) {
	}

	/** What the passenger would agree to now. */
	@Schema(name = "RecurringSeatBookingProposal")
	public record Proposal(String departureTime, @Schema(types = { "string", "null" }) String pickupTime,
			@Schema(types = { "string", "null" }) String dropoffTime, Money payablePerDay) {
	}

	/**
	 * @param freeToCancel only with BOOKED: whether pausing or ending would cancel this day now
	 * @param byHand only with BOOKED, and only {@code true}: booked by itself, so pausing or ending never cancels it
	 * @param reason exactly with MISSED
	 */
	@Schema(name = "RecurringSeatBookingDay")
	public record Day(LocalDate date, @Schema(types = { "string", "null" }, format = "uuid") UUID rideId,
			@Schema(types = { "string", "null" }, format = "uuid") UUID bookingId,
			@Schema(types = { "string", "null" }) String bookingCode,
			@Schema(types = { "boolean", "null" }) Boolean freeToCancel,
			@Schema(types = { "boolean", "null" }) Boolean byHand, DayState state,
			@Schema(types = { "string", "null" }) MissReason reason, @Schema(nullable = true) Money payable) {
	}

}
