package com.condoride.api.safety.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.contact.application.ContactTypes.ReportedChat;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.safety.application.DeskViews.Closing;
import com.condoride.api.safety.application.DeskViews.Contacts;
import com.condoride.api.safety.application.DeskViews.Detail;
import com.condoride.api.safety.application.DeskViews.Item;
import com.condoride.api.safety.application.DeskViews.NewNote;
import com.condoride.api.safety.application.DeskViews.Summary;
import com.condoride.api.safety.application.SafetyDesk;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The safety desk (API specification §2.9.10). */
@Tag(name = "Admin: safety")
@RestController
@RequestMapping("/admin/v1/incidents")
@PreAuthorize("hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER','SAFETY_OFFICER')")
class AdminIncidentController {

	private final SafetyDesk desk;

	AdminIncidentController(SafetyDesk desk) {
		this.desk = desk;
	}

	@Operation(operationId = "adminIncidentSummary", summary = "How many calls for help are open and being handled")
	@GetMapping("/summary")
	Summary summary() {
		return desk.summary();
	}

	@Operation(operationId = "adminListIncidents", summary = "Open and handled ones, or closed ones; newest first")
	@GetMapping
	CursorPage<Item> list(@RequestParam(defaultValue = "false") boolean closed,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit) {
		return desk.list(closed, cursor, limit);
	}

	@Operation(operationId = "adminGetIncident", summary = "Everything about one, with masked phone numbers")
	@GetMapping("/{id}")
	Detail get(@PathVariable UUID id) {
		return desk.get(id);
	}

	@Operation(operationId = "adminGetIncidentContacts",
			summary = "Full phone numbers of the reporter, the driver and the trusted contacts; every reading is audited")
	@GetMapping("/{id}/contacts")
	ResponseEntity<Contacts> contacts(@PathVariable UUID id) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(desk.contacts(CurrentUser.id(), id));
	}

	@Operation(operationId = "adminGetIncidentChat",
			summary = "What passenger and driver wrote to each other; every reading is audited")
	@GetMapping("/{id}/chat")
	ResponseEntity<List<ReportedChat>> chat(@PathVariable UUID id) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(desk.chat(CurrentUser.id(), id));
	}

	@Operation(operationId = "adminTakeIncident", summary = "I take care of it, also instead of a colleague")
	@PostMapping("/{id}/take")
	Detail take(@PathVariable UUID id) {
		return desk.take(CurrentUser.id(), id);
	}

	@Operation(operationId = "adminAddIncidentNote", summary = "Write down what was done, also after closing")
	@PostMapping("/{id}/notes")
	Detail note(@PathVariable UUID id, @Valid @RequestBody NewNote request) {
		return desk.note(CurrentUser.id(), id, request.note());
	}

	@Operation(operationId = "adminCloseIncident", summary = "Close one that somebody has taken; ends the links to follow it")
	@PostMapping("/{id}/close")
	Detail close(@PathVariable UUID id, @Valid @RequestBody Closing request) {
		return desk.close(CurrentUser.id(), id, request);
	}

}
