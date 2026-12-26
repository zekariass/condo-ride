package com.condoride.api.admin.api;

import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.admin.application.AuditLog;
import com.condoride.api.admin.application.AuditLog.Entry;
import com.condoride.api.admin.application.AuditLog.Filter;
import com.condoride.api.platform.web.paging.CursorPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** What staff did (API specification §2.9.15). */
@Tag(name = "Admin: settings")
@RestController
@RequestMapping("/admin/v1/audit-logs")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
class AdminAuditController {

	private final AuditLog log;

	AdminAuditController(AuditLog log) {
		this.log = log;
	}

	@Operation(operationId = "adminListAuditLogs", summary = "The audit log, newest first")
	@GetMapping
	CursorPage<Entry> list(
			@Parameter(description = "An action, or the words it starts with: DRIVER, DRIVER_DOCUMENT") @RequestParam(
					required = false) @Pattern(regexp = "[A-Z]+(_[A-Z]+)*") @Size(max = 64) String action,
			@RequestParam(required = false) UUID actorId, @RequestParam(required = false) @Size(max = 64) String targetType,
			@RequestParam(required = false) @Size(max = 64) String targetId,
			@Parameter(description = "Days in Addis Ababa, both included") @RequestParam(required = false) LocalDate from,
			@RequestParam(required = false) LocalDate to, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return log.list(new Filter(action, actorId, targetType, targetId, from, to), cursor, limit);
	}

}
