package com.condoride.api.booking.api;

import java.net.URI;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.booking.application.RecurringSeatBookings;
import com.condoride.api.booking.application.RepeatCommands.NewRepeat;
import com.condoride.api.booking.application.RepeatCommands.PreviewRequest;
import com.condoride.api.booking.application.RepeatCommands.RepeatPatch;
import com.condoride.api.booking.application.RepeatViews.Preview;
import com.condoride.api.booking.application.RepeatViews.RecurringSeatBooking;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.IfMatch;
import com.condoride.api.platform.web.idempotency.Idempotent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Repeating seat bookings (API specification §3.14). Reading carries no ETag: the days change without a new version.
 * {@code If-Match} takes the {@code version} of the body.
 */
@Tag(name = "Repeating bookings")
@RestController
@RequestMapping("/v1/recurring-seat-bookings")
@PreAuthorize("hasRole('PASSENGER')")
class RecurringSeatBookingController {

	private final RecurringSeatBookings repeats;

	RecurringSeatBookingController(RecurringSeatBookings repeats) {
		this.repeats = repeats;
	}

	@Operation(operationId = "previewRecurringSeatBooking",
			summary = "What repeating this ride would book and cost; reserves nothing")
	@PostMapping("/preview")
	Preview preview(@Valid @RequestBody PreviewRequest request) {
		return repeats.preview(CurrentUser.id(), request);
	}

	@Operation(operationId = "createRecurringSeatBooking",
			summary = "Repeat a seat on a driver's schedule; books the coming days that have seats")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	ResponseEntity<RecurringSeatBooking> create(@Valid @RequestBody NewRepeat request) {
		RecurringSeatBooking created = repeats.create(CurrentUser.id(), request);
		return ResponseEntity.created(URI.create("/v1/recurring-seat-bookings/" + created.id()))
			.eTag(tag(created))
			.body(created);
	}

	@Operation(operationId = "listRecurringSeatBookings", summary = "My active and paused ones, oldest first")
	@GetMapping
	List<RecurringSeatBooking> list() {
		return repeats.list(CurrentUser.id());
	}

	@Operation(operationId = "getRecurringSeatBooking", summary = "One of mine, also when it has ended")
	@GetMapping("/{id}")
	RecurringSeatBooking get(@PathVariable UUID id) {
		return repeats.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "updateRecurringSeatBooking",
			summary = "Change days or end, pause, resume, end; send If-Match to reject concurrent edits")
	@PatchMapping("/{id}")
	ResponseEntity<RecurringSeatBooking> update(@PathVariable UUID id, @Valid @RequestBody RepeatPatch patch,
			@RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) {
		RecurringSeatBooking updated = repeats.update(CurrentUser.id(), id, IfMatch.versions(ifMatch), patch);
		return ResponseEntity.ok().eTag(tag(updated)).body(updated);
	}

	@Operation(operationId = "skipRecurringSeatBookingDay",
			summary = "Leave one day out; its booking is cancelled if that is free, else INVALID_STATE (409)")
	@PutMapping("/{id}/skips/{date}")
	RecurringSeatBooking skip(@PathVariable UUID id, @PathVariable LocalDate date) {
		return repeats.skip(CurrentUser.id(), id, date);
	}

	@Operation(operationId = "unskipRecurringSeatBookingDay",
			summary = "Take the skip back and book the day if seats are free")
	@DeleteMapping("/{id}/skips/{date}")
	RecurringSeatBooking unskip(@PathVariable UUID id, @PathVariable LocalDate date) {
		return repeats.unskip(CurrentUser.id(), id, date);
	}

	private static String tag(RecurringSeatBooking repeat) {
		return "\"" + repeat.version() + "\"";
	}

}
