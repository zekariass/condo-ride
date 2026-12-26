package com.condoride.api.reporting.api;

import java.io.IOException;
import java.util.List;

import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.reporting.application.Exports;
import com.condoride.api.reporting.application.Exports.Download;
import com.condoride.api.reporting.application.Exports.ExportEntry;
import com.condoride.api.reporting.application.Exports.ExportRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Files for the Transport Bureau, the Ministry and the revenue office (API specification §2.9.13). */
@Tag(name = "Admin: reports")
@RestController
@RequestMapping("/admin/v1/reports/exports")
@PreAuthorize("hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER','FINANCE_OFFICER','FINANCE_APPROVER')")
class AdminExportController {

	private final Exports exports;

	AdminExportController(Exports exports) {
		this.exports = exports;
	}

	@Operation(operationId = "adminMakeExport", summary = "Makes a file and records who made it, for whom and why. "
			+ "Driver earnings are for finance, everything else for operations and platform administrators")
	@ApiResponse(responseCode = "200", description = "The file",
			content = @Content(mediaType = "text/csv", schema = @Schema(type = "string", format = "binary")))
	@PostMapping
	void make(@Valid @RequestBody ExportRequest request, Authentication caller, HttpServletResponse response)
			throws IOException {
		try (Download file = exports.make(CurrentUser.id(), roles(caller), request)) {
			response.setContentType("text/csv;charset=UTF-8");
			response.setContentLengthLong(file.sizeBytes());
			response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
					ContentDisposition.attachment().filename(file.fileName()).build().toString());
			file.sendTo(response.getOutputStream());
		}
	}

	@Operation(operationId = "adminListExports", summary = "Files made so far that the caller could make, newest first")
	@GetMapping
	CursorPage<ExportEntry> list(Authentication caller, @RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		return exports.list(roles(caller), cursor, limit);
	}

	private static List<String> roles(Authentication caller) {
		return caller.getAuthorities()
			.stream()
			.map(authority -> authority.getAuthority().replaceFirst("^ROLE_", ""))
			.toList();
	}

}
