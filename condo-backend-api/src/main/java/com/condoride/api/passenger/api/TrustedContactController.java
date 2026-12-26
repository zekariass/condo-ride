package com.condoride.api.passenger.api;

import java.util.List;
import java.util.UUID;

import com.condoride.api.passenger.application.TrustedContact;
import com.condoride.api.passenger.application.TrustedContacts;
import com.condoride.api.platform.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Whom to tell when I call for help (API specification §2.1). */
@Tag(name = "Safety")
@RestController
@RequestMapping("/v1/me/trusted-contacts")
class TrustedContactController {

	private final TrustedContacts contacts;

	TrustedContactController(TrustedContacts contacts) {
		this.contacts = contacts;
	}

	@Operation(operationId = "listTrustedContacts", summary = "Who gets an SMS when I call for help, 3 at most")
	@GetMapping
	List<TrustedContactView> list() {
		return contacts.of(CurrentUser.id()).stream().map(TrustedContactView::of).toList();
	}

	@Operation(operationId = "addTrustedContact",
			summary = "Consents to telling them where I am when I call for help; a number that is there gets the new name")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	TrustedContactView add(@Valid @RequestBody NewTrustedContact request) {
		return TrustedContactView.of(contacts.add(CurrentUser.id(), request.name(), request.phone()));
	}

	@Operation(operationId = "deleteTrustedContact", summary = "Also when it is gone already")
	@DeleteMapping("/{id}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void delete(@PathVariable UUID id) {
		contacts.remove(CurrentUser.id(), id);
	}

	@Schema(name = "NewTrustedContact")
	record NewTrustedContact(@NotBlank @Size(max = 60) String name,
			@Schema(description = "Ethiopian mobile number in any usual form") @NotBlank @Size(max = 32) String phone) {

		@Override
		public String toString() {
			return "NewTrustedContact[]";
		}

	}

	@Schema(name = "TrustedContact")
	record TrustedContactView(UUID id, String name, @Schema(description = "E.164") String phone) {

		static TrustedContactView of(TrustedContact contact) {
			return new TrustedContactView(contact.id(), contact.name(), contact.phone());
		}

		@Override
		public String toString() {
			return "TrustedContactView[id=" + id + "]";
		}

	}

}
