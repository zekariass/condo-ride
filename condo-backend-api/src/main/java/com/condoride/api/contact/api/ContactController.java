package com.condoride.api.contact.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.contact.application.Chats;
import com.condoride.api.contact.application.ContactTypes.Chat;
import com.condoride.api.contact.application.ContactTypes.Contact;
import com.condoride.api.contact.application.ContactTypes.Message;
import com.condoride.api.contact.application.ContactTypes.NewMessage;
import com.condoride.api.contact.application.ContactTypes.Read;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.idempotency.Idempotent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Passenger and driver of a booking reach each other (API specification §2.10). */
@Tag(name = "Contact")
@RestController
class ContactController {

	private final Chats chats;

	ContactController(Chats chats) {
		this.chats = chats;
	}

	@Operation(operationId = "getContact",
			summary = "The other person of a booking: unread messages, and the phone number around the ride")
	@GetMapping("/v1/contacts/{bookingId}")
	ResponseEntity<Contact> contact(@PathVariable UUID bookingId) {
		return uncached(chats.contact(CurrentUser.id(), bookingId));
	}

	@Operation(operationId = "listRideContacts", summary = "The same for everybody with a seat on my ride")
	@GetMapping("/v1/driver/rides/{id}/contacts")
	@PreAuthorize("hasRole('DRIVER')")
	ResponseEntity<List<Contact>> passengers(@PathVariable UUID id) {
		return uncached(chats.passengers(CurrentUser.id(), id));
	}

	@Operation(operationId = "getChat", summary = "What the two have written, oldest first")
	@GetMapping("/v1/contacts/{bookingId}/messages")
	ResponseEntity<Chat> chat(@PathVariable UUID bookingId) {
		return uncached(chats.chat(CurrentUser.id(), bookingId));
	}

	@Operation(operationId = "writeChatMessage", summary = "Write to the other person of a booking")
	@PostMapping("/v1/contacts/{bookingId}/messages")
	@ResponseStatus(HttpStatus.CREATED)
	@Idempotent
	Message write(@PathVariable UUID bookingId, @Valid @RequestBody NewMessage request) {
		return chats.write(CurrentUser.id(), bookingId, request.text());
	}

	@Operation(operationId = "readChat", summary = "I have read up to this message")
	@PutMapping("/v1/contacts/{bookingId}/read")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void read(@PathVariable UUID bookingId, @Valid @RequestBody Read request) {
		chats.read(CurrentUser.id(), bookingId, request.until());
	}

	private static <T> ResponseEntity<T> uncached(T body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}

}
