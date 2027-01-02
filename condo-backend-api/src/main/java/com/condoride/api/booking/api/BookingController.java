package com.condoride.api.booking.api;

import java.util.UUID;

import com.condoride.api.booking.application.BookingCommands.Cancellation;
import com.condoride.api.booking.application.BookingCommands.LeaveReminder;
import com.condoride.api.booking.application.BookingCommands.NewBooking;
import com.condoride.api.booking.application.BookingCommands.NewQuote;
import com.condoride.api.booking.application.BookingTypes.Scope;
import com.condoride.api.booking.application.BookingViews.Booking;
import com.condoride.api.booking.application.BookingViews.CancellationPreview;
import com.condoride.api.booking.application.BookingViews.FareQuote;
import com.condoride.api.booking.application.Bookings;
import com.condoride.api.booking.application.FareQuotes;
import com.condoride.api.booking.application.SeatPayments;
import com.condoride.api.payment.application.PaymentView;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.problem.FieldErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Quotes and bookings of passengers (API specification §2.4, §3.5). */
@Tag(name = "Bookings")
@RestController
@RequestMapping("/v1")
@PreAuthorize("hasRole('PASSENGER')")
class BookingController {

	private final FareQuotes quotes;

	private final Bookings bookings;

	private final SeatPayments payments;

	BookingController(FareQuotes quotes, Bookings bookings, SeatPayments payments) {
		this.payments = payments;
		this.quotes = quotes;
		this.bookings = bookings;
	}

	@Operation(operationId = "createFareQuote",
			summary = "The price of a section of a ride, valid for some minutes; reserves no seats")
	@PostMapping("/fare-quotes")
	@ResponseStatus(HttpStatus.CREATED)
	FareQuote quote(@Valid @RequestBody NewQuote request) {
		return quotes.quote(CurrentUser.id(), request);
	}

	@Operation(operationId = "createBooking", summary = "Book what a quote describes: confirmed at once for cash, or HELD until holdExpiresAt to be paid online")
	@PostMapping("/bookings")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	Booking create(@Valid @RequestBody NewBooking request) {
		return bookings.create(CurrentUser.id(), request);
	}

	@Operation(operationId = "listMyBookings", summary = "Upcoming bookings soonest first, or past ones newest first")
	@GetMapping("/bookings")
	CursorPage<Booking> list(
			@Parameter(schema = @Schema(allowableValues = { "upcoming", "past" }, defaultValue = "upcoming")) @RequestParam(
					defaultValue = "upcoming") String scope,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		Scope wanted = switch (scope) {
			case "upcoming" -> Scope.UPCOMING;
			case "past" -> Scope.PAST;
			default -> throw FieldErrors.of("scope", "must be upcoming or past");
		};
		return bookings.list(CurrentUser.id(), wanted, cursor, limit);
	}

	@Operation(operationId = "getMyBooking", summary = "One of my bookings, with PIN and QR code while it is confirmed")
	@GetMapping("/bookings/{id}")
	Booking get(@PathVariable UUID id) {
		return bookings.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "payBooking",
			summary = "Start or resume the online payment of a HELD booking; open checkoutUrl to pay, then ask GET /v1/payments/{id}")
	@PostMapping("/bookings/{id}/payments")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	PaymentView pay(@PathVariable UUID id) {
		return payments.pay(CurrentUser.id(), id);
	}

	@Operation(operationId = "previewBookingCancellation", summary = "Fee and refund if cancelled now; changes nothing")
	@GetMapping("/bookings/{id}/cancellation-preview")
	CancellationPreview previewCancellation(@PathVariable UUID id) {
		return bookings.previewCancellation(CurrentUser.id(), id);
	}

	@Operation(operationId = "cancelMyBooking",
			summary = "Cancel before the ride starts, as previewed; QUOTE_CHANGED (409) when the preview no longer holds")
	@PostMapping("/bookings/{id}/cancel")
	@Idempotent
	Booking cancel(@PathVariable UUID id, @Valid @RequestBody Cancellation request) {
		return bookings.cancel(CurrentUser.id(), id, request);
	}

	@Operation(operationId = "setLeaveReminder",
			summary = "How long I walk to the pickup, for the reminder to leave; null turns it off")
	@PutMapping("/bookings/{id}/leave-reminder")
	Booking leaveReminder(@PathVariable UUID id, @Valid @RequestBody LeaveReminder request) {
		return bookings.setLeaveReminder(CurrentUser.id(), id, request.walkMinutes());
	}

}
