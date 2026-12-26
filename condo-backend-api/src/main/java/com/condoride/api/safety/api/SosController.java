package com.condoride.api.safety.api;

import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.safety.application.CallsForHelp;
import com.condoride.api.safety.application.SosTypes.NewSos;
import com.condoride.api.safety.application.SosTypes.OpenSos;
import com.condoride.api.safety.application.SosTypes.PhonePosition;
import com.condoride.api.safety.application.SosTypes.Sos;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Calling for help on a ride, for its driver and its passengers (API specification §2.6). */
@Tag(name = "Safety")
@RestController
@RequestMapping("/v1/sos")
class SosController {

	private final CallsForHelp calls;

	SosController(CallsForHelp calls) {
		this.calls = calls;
	}

	@Operation(operationId = "callForHelp",
			summary = "Tells the safety desk and my trusted contacts; repeating it on the same ride is the same call")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	Sos call(@Valid @RequestBody NewSos request) {
		return calls.call(CurrentUser.id(), request);
	}

	@Operation(operationId = "getOpenSos", summary = "My call for help on this ride that the safety desk has not closed")
	@GetMapping
	OpenSos open(@RequestParam UUID rideId) {
		return new OpenSos(calls.open(CurrentUser.id(), rideId));
	}

	@Operation(operationId = "updateSosLocation",
			summary = "Where my phone is now; answers how the call stands, so that the app need not ask")
	@PutMapping("/{id}/location")
	Sos location(@PathVariable UUID id, @Valid @RequestBody PhonePosition position) {
		return calls.moved(CurrentUser.id(), id, position);
	}

	@Operation(operationId = "reportSafe", summary = "I am safe; my trusted contacts are told, the safety desk still checks")
	@PostMapping("/{id}/safe")
	Sos safe(@PathVariable UUID id) {
		return calls.safe(CurrentUser.id(), id);
	}

}
