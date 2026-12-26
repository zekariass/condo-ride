package com.condoride.api.admin.api;

import java.util.UUID;

import com.condoride.api.admin.application.DataProtection;
import com.condoride.api.admin.application.DataProtectionViews.DataBreach;
import com.condoride.api.admin.application.DataProtectionViews.DataBreachEntry;
import com.condoride.api.admin.application.DataProtectionViews.DataRequest;
import com.condoride.api.admin.application.DataProtectionViews.DataRequestAnswer;
import com.condoride.api.admin.application.DataProtectionViews.NewDataRequest;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import com.condoride.api.platform.web.paging.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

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

/** The log of requests about personal data and the register of breaches (API specification §2.9.16, REG-08). */
@Tag(name = "Admin: data protection")
@RestController
@RequestMapping("/admin/v1")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
class AdminDataProtectionController {

	private static final String REQUESTS = "hasAnyRole('PLATFORM_ADMIN','SUPPORT_AGENT')";

	private final DataProtection dataProtection;

	AdminDataProtectionController(DataProtection dataProtection) {
		this.dataProtection = dataProtection;
	}

	@Operation(operationId = "adminListDataRequests", summary = "What people asked about their data. open: the most "
			+ "urgent first; otherwise those answered, newest first")
	@GetMapping("/data-requests")
	@PreAuthorize(REQUESTS)
	CursorPage<DataRequest> requests(@RequestParam(defaultValue = "true") boolean open,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		return dataProtection.requests(open, cursor, limit);
	}

	@Operation(operationId = "adminAddDataRequest", summary = "Writes a request down")
	@PostMapping("/data-requests")
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize(REQUESTS)
	@Idempotent
	DataRequest add(@Valid @RequestBody NewDataRequest request) {
		return dataProtection.add(CurrentUser.id(), request);
	}

	@Operation(operationId = "adminAnswerDataRequest", summary = "OPEN → DONE or REFUSED, for good")
	@PostMapping("/data-requests/{id}/answer")
	@PreAuthorize(REQUESTS)
	@Idempotent
	DataRequest answer(@PathVariable UUID id, @Valid @RequestBody DataRequestAnswer request) {
		return dataProtection.answer(CurrentUser.id(), id, request);
	}

	@Operation(operationId = "adminListDataBreaches", summary = "The register of breaches, newest first")
	@GetMapping("/data-breaches")
	CursorPage<DataBreach> breaches(@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return dataProtection.breaches(cursor, limit);
	}

	@Operation(operationId = "adminAddDataBreach", summary = "Writes a breach down")
	@PostMapping("/data-breaches")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	DataBreach add(@Valid @RequestBody DataBreachEntry request) {
		return dataProtection.add(CurrentUser.id(), request);
	}

	@Operation(operationId = "adminChangeDataBreach", summary = "Replaces the entry; close: for good, and only when "
			+ "measures, authority and people are filled in. INVALID_STATE when it was changed since version")
	@PutMapping("/data-breaches/{id}")
	DataBreach change(@PathVariable UUID id, @Valid @RequestBody DataBreachChange request) {
		return dataProtection.change(CurrentUser.id(), id, request.version(), request.entry(), request.close());
	}

	@Schema(name = "DataBreachChange")
	record DataBreachChange(@NotNull Integer version, @NotNull @Valid DataBreachEntry entry, boolean close) {
	}

}
