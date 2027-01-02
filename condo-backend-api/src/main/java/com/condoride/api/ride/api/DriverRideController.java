package com.condoride.api.ride.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.ride.application.DriverRides;
import com.condoride.api.ride.application.RecurringSchedules;
import com.condoride.api.ride.application.RideCommands.Cancellation;
import com.condoride.api.ride.application.RideCommands.NewRide;
import com.condoride.api.ride.application.RideCommands.NewSchedule;
import com.condoride.api.ride.application.RideCommands.RideDraft;
import com.condoride.api.ride.application.RideCommands.SchedulePatch;
import com.condoride.api.ride.application.RideCommands.Start;
import com.condoride.api.ride.application.RideOperations;
import com.condoride.api.ride.application.RideTypes.Scope;
import com.condoride.api.ride.application.RideViews.DriverRide;
import com.condoride.api.ride.application.RideViews.Estimate;
import com.condoride.api.ride.application.RideViews.PaymentWays;
import com.condoride.api.ride.application.RideViews.Schedule;
import com.condoride.api.ride.application.RideViews.SchedulePair;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Publishing rides and recurring schedules (API specification §2.5, §3.10). */
@Tag(name = "Driver rides")
@RestController
@RequestMapping("/v1/driver")
@PreAuthorize("hasRole('DRIVER')")
class DriverRideController {

	private final DriverRides rides;

	private final RideOperations operations;

	private final RecurringSchedules schedules;

	DriverRideController(DriverRides rides, RideOperations operations, RecurringSchedules schedules) {
		this.rides = rides;
		this.operations = operations;
		this.schedules = schedules;
	}

	@Operation(operationId = "estimateRide",
			summary = "Planned times, fares and full-occupancy earnings of a journey; an estimate, nothing is stored")
	@PostMapping("/earnings/estimate")
	Estimate estimate(@Valid @RequestBody RideDraft draft) {
		return rides.estimate(CurrentUser.id(), draft);
	}

	@Operation(operationId = "getPaymentWays",
			summary = "How passengers can pay at present: online on every ride, in cash where the driver agrees to it")
	@GetMapping("/payment-ways")
	PaymentWays paymentWays() {
		return rides.paymentWays();
	}

	@Operation(operationId = "publishRide", summary = "Publish a ride on a registered route")
	@PostMapping("/rides")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	DriverRide publish(@Valid @RequestBody NewRide request) {
		return rides.publish(CurrentUser.id(), request);
	}

	@Operation(operationId = "listMyRides", summary = "Upcoming rides soonest first, or past rides newest first")
	@GetMapping("/rides")
	CursorPage<DriverRide> list(
			@Parameter(schema = @Schema(allowableValues = { "upcoming", "past" }, defaultValue = "upcoming")) @RequestParam(
					defaultValue = "upcoming") String scope,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		Scope wanted = switch (scope) {
			case "upcoming" -> Scope.UPCOMING;
			case "past" -> Scope.PAST;
			default -> throw FieldErrors.of("scope", "must be upcoming or past");
		};
		return rides.list(CurrentUser.id(), wanted, cursor, limit);
	}

	@Operation(operationId = "getMyRide", summary = "One of my rides with its stops and seats per segment")
	@GetMapping("/rides/{id}")
	DriverRide get(@PathVariable UUID id) {
		return rides.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "cancelMyRide", summary = "Cancel before the ride starts; INVALID_STATE (409) afterwards")
	@PostMapping("/rides/{id}/cancel")
	@Idempotent
	DriverRide cancel(@PathVariable UUID id, @Valid @RequestBody Cancellation request) {
		return rides.cancel(CurrentUser.id(), id, request.reason());
	}

	@Operation(operationId = "makeMyRideReady",
			summary = "Open boarding, at most 60 minutes before departure; a ride that is already READY_TO_DEPART is returned")
	@PostMapping("/rides/{id}/ready")
	@Idempotent
	DriverRide ready(@PathVariable UUID id) {
		return operations.ready(CurrentUser.id(), id);
	}

	@Operation(operationId = "startMyRide",
			summary = "Leave the first pickup stop, at most 10 minutes before departure; BOOKINGS_UNRESOLVED (409) with bookingIds")
	@PostMapping("/rides/{id}/start")
	@Idempotent
	DriverRide start(@PathVariable UUID id, @Valid @RequestBody(required = false) Start request) {
		return operations.start(CurrentUser.id(), id, request == null ? null : request.deviceRecordedAt());
	}

	@Operation(operationId = "operateMyRideAnyway",
			summary = "CONDITIONAL departure, before its decision deadline: the minimum no longer counts")
	@PostMapping("/rides/{id}/operate-anyway")
	@Idempotent
	DriverRide operateAnyway(@PathVariable UUID id) {
		return operations.operateAnyway(CurrentUser.id(), id);
	}

	@Operation(operationId = "createRecurringSchedule",
			summary = "Weekly schedule, optionally with a linked but independent return; publishes the coming days at once")
	@PostMapping("/recurring-schedules")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	SchedulePair createSchedule(@Valid @RequestBody NewSchedule request) {
		return schedules.create(CurrentUser.id(), request);
	}

	@Operation(operationId = "listMyRecurringSchedules", summary = "My schedules, oldest first")
	@GetMapping("/recurring-schedules")
	List<Schedule> schedules() {
		return schedules.list(CurrentUser.id());
	}

	@Operation(operationId = "getMyRecurringSchedule", summary = "One of my schedules with its next rides")
	@GetMapping("/recurring-schedules/{id}")
	Schedule schedule(@PathVariable UUID id) {
		return schedules.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "updateMyRecurringSchedule",
			summary = "Change, pause, resume or end; rides already published stay as they are, ENDED is final")
	@PatchMapping("/recurring-schedules/{id}")
	Schedule updateSchedule(@PathVariable UUID id, @Valid @RequestBody SchedulePatch patch) {
		return schedules.change(CurrentUser.id(), id, patch);
	}

}
