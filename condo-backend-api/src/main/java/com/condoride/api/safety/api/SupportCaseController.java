package com.condoride.api.safety.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.safety.application.SupportCases;
import com.condoride.api.safety.application.SupportTypes.CaseView;
import com.condoride.api.safety.application.SupportTypes.Conversation;
import com.condoride.api.safety.application.SupportTypes.NewCase;
import com.condoride.api.safety.application.SupportTypes.NewText;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Asking for help and reporting something, for passengers and drivers (API specification §2.6). */
@Tag(name = "Support")
@RestController
@RequestMapping("/v1/support-cases")
class SupportCaseController {

	private final SupportCases cases;

	SupportCaseController(SupportCases cases) {
		this.cases = cases;
	}

	@Operation(operationId = "openSupportCase", summary = "Ask for help or report something, also about one of my trips")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	Conversation open(@Valid @RequestBody NewCase request) {
		return cases.open(CurrentUser.id(), request);
	}

	@Operation(operationId = "listSupportCases", summary = "My cases, the latest first, 50 at most")
	@GetMapping
	List<CaseView> list() {
		return cases.list(CurrentUser.id());
	}

	@Operation(operationId = "getSupportCase", summary = "One of my cases with what was said")
	@GetMapping("/{id}")
	Conversation get(@PathVariable UUID id) {
		return cases.get(CurrentUser.id(), id);
	}

	@Operation(operationId = "writeToSupportCase",
			summary = "Write to Condo Ride; opens a case again that was closed a short time ago")
	@PostMapping("/{id}/messages")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	Conversation write(@PathVariable UUID id, @Valid @RequestBody NewText request) {
		return cases.write(CurrentUser.id(), id, request.text());
	}

}
