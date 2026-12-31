package com.condoride.api.safety.api;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.contact.application.ContactTypes.ReportedChat;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.paging.CursorPage;
import com.condoride.api.safety.application.SupportStaff;
import com.condoride.api.safety.application.SupportTypes.CaseContacts;
import com.condoride.api.safety.application.SupportTypes.Closing;
import com.condoride.api.safety.application.SupportTypes.Desk;
import com.condoride.api.safety.application.SupportTypes.Detail;
import com.condoride.api.safety.application.SupportTypes.Item;
import com.condoride.api.safety.application.SupportTypes.Move;
import com.condoride.api.safety.application.SupportTypes.NewText;
import com.condoride.api.safety.application.SupportTypes.Status;
import com.condoride.api.safety.application.SupportTypes.Summary;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

/** The support desk, and reports for the safety desk (API specification §2.9.11). */
@Tag(name = "Admin: support")
@RestController
@RequestMapping("/admin/v1/support-cases")
@PreAuthorize("hasAnyRole('PLATFORM_ADMIN','OPERATIONS_MANAGER','SAFETY_OFFICER','SUPPORT_AGENT')")
class AdminSupportCaseController {

	private final SupportStaff staff;

	AdminSupportCaseController(SupportStaff staff) {
		this.staff = staff;
	}

	@Operation(operationId = "adminSupportSummary", summary = "How many users wait for an answer, at the desks I work at")
	@GetMapping("/summary")
	Summary summary(HttpServletRequest request) {
		return staff.summary(desks(request));
	}

	@Operation(operationId = "adminListSupportCases", summary = "Who waits longest comes first; others: the latest first")
	@GetMapping
	CursorPage<Item> list(@RequestParam(defaultValue = "OPEN") Status status,
			@RequestParam(required = false) Desk desk, @RequestParam(defaultValue = "false") boolean mine,
			@Parameter(description = "Code, or the end of a phone number; the other filters then do not count") @RequestParam(
					required = false) String q,
			@RequestParam(required = false) String cursor, @RequestParam(required = false) Integer limit,
			HttpServletRequest request) {
		Set<Desk> desks = desks(request);
		if (q != null && !q.isBlank()) {
			return staff.search(desks, q);
		}
		if (desk != null) {
			desks.retainAll(Set.of(desk));
		}
		return staff.list(desks, status, mine ? CurrentUser.id() : null, cursor, limit);
	}

	@Operation(operationId = "adminGetSupportCase", summary = "Everything about one, with a masked phone number")
	@GetMapping("/{id}")
	Detail get(@PathVariable UUID id, HttpServletRequest request) {
		return staff.get(desks(request), CurrentUser.id(), id);
	}

	@Operation(operationId = "adminGetSupportCaseContacts",
			summary = "Full phone numbers of the user and of the driver of their trip; every reading is audited")
	@GetMapping("/{id}/contacts")
	ResponseEntity<CaseContacts> contacts(@PathVariable UUID id, HttpServletRequest request) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(staff.contacts(desks(request), CurrentUser.id(), id));
	}

	@Operation(operationId = "adminGetSupportCaseChat",
			summary = "Reports of the safety desk only: what passenger and driver wrote to each other; every reading is audited")
	@GetMapping("/{id}/chat")
	ResponseEntity<List<ReportedChat>> chat(@PathVariable UUID id, HttpServletRequest request) {
		return ResponseEntity.ok()
			.cacheControl(CacheControl.noStore())
			.body(staff.chat(desks(request), CurrentUser.id(), id));
	}

	@Operation(operationId = "adminTakeSupportCase", summary = "I take care of it, also instead of a colleague")
	@PostMapping("/{id}/take")
	Detail take(@PathVariable UUID id, HttpServletRequest request) {
		return staff.take(desks(request), CurrentUser.id(), id);
	}

	@Operation(operationId = "adminAnswerSupportCase", summary = "Write to the user, who gets a message")
	@PostMapping("/{id}/messages")
	Detail answer(@PathVariable UUID id, @Valid @RequestBody NewText text, HttpServletRequest request) {
		return staff.answer(desks(request), CurrentUser.id(), id, text.text());
	}

	@Operation(operationId = "adminAddSupportNote", summary = "For colleagues only; also after closing")
	@PostMapping("/{id}/notes")
	Detail note(@PathVariable UUID id, @Valid @RequestBody NewText text, HttpServletRequest request) {
		return staff.note(desks(request), CurrentUser.id(), id, text.text());
	}

	@Operation(operationId = "adminMoveSupportCase",
			summary = "Another topic; it may leave my desk, so nothing is returned")
	@PutMapping("/{id}/topic")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void move(@PathVariable UUID id, @Valid @RequestBody Move move, HttpServletRequest request) {
		staff.move(desks(request), CurrentUser.id(), id, move.topic());
	}

	@Operation(operationId = "adminCloseSupportCase", summary = "Close it; the user is told and may still write for a while")
	@PostMapping("/{id}/close")
	Detail close(@PathVariable UUID id, @Valid @RequestBody Closing closing, HttpServletRequest request) {
		return staff.close(desks(request), CurrentUser.id(), id, closing);
	}

	/** Reports about people's safety are not for everybody who answers questions. */
	private static Set<Desk> desks(HttpServletRequest request) {
		Set<Desk> desks = EnumSet.noneOf(Desk.class);
		boolean all = request.isUserInRole("PLATFORM_ADMIN") || request.isUserInRole("OPERATIONS_MANAGER");
		if (all || request.isUserInRole("SUPPORT_AGENT")) {
			desks.add(Desk.SUPPORT);
		}
		if (all || request.isUserInRole("SAFETY_OFFICER")) {
			desks.add(Desk.SAFETY);
		}
		return desks;
	}

}
