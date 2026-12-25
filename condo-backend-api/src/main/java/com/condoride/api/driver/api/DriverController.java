package com.condoride.api.driver.api;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.condoride.api.driver.application.DriverDocuments;
import com.condoride.api.driver.application.DriverDocuments.NewDocument;
import com.condoride.api.driver.application.DriverOnboarding;
import com.condoride.api.driver.application.DriverViews.DocumentUpload;
import com.condoride.api.driver.application.DriverViews.DriverDocument;
import com.condoride.api.driver.application.DriverViews.DriverProfileView;
import com.condoride.api.driver.application.DriverViews.OperatorTypeView;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.identity.application.NameRules;
import com.condoride.api.platform.security.CurrentUser;
import com.condoride.api.platform.web.problem.FieldErrors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Driver onboarding in the app (API specification §2.5). Vehicles are in the fleet module. */
@Tag(name = "Driver onboarding")
@RestController
@RequestMapping("/v1/driver")
class DriverController {

	private final DriverOnboarding onboarding;

	private final DriverDocuments documents;

	DriverController(DriverOnboarding onboarding, DriverDocuments documents) {
		this.onboarding = onboarding;
		this.documents = documents;
	}

	@Operation(operationId = "listOperatorTypes", summary = "Enabled operator types with their documents")
	@GetMapping("/operator-types")
	List<OperatorTypeView> operatorTypes() {
		return onboarding.operatorTypes();
	}

	@Operation(operationId = "startDriverApplication", summary = "Apply to drive; INVALID_STATE (409) when one exists")
	@PostMapping("/application")
	@ResponseStatus(HttpStatus.CREATED)
	DriverProfileView apply(@Valid @RequestBody DriverApplicationRequest request) {
		return onboarding.apply(CurrentUser.id(), request.operatorType());
	}

	@Operation(operationId = "getDriverProfile",
			summary = "My application: status, checklist, vehicles; NOT_FOUND when I never applied")
	@GetMapping("/profile")
	DriverProfileView profile() {
		return onboarding.profile(CurrentUser.id());
	}

	@Operation(operationId = "updateDriverProfile",
			summary = "Change name or licence grade, only while APPLICANT or CHANGES_REQUESTED")
	@PatchMapping("/profile")
	DriverProfileView update(@Valid @RequestBody DriverProfilePatch patch) {
		FieldErrors errors = new FieldErrors();
		String firstName = NameRules.clean("firstName", patch.firstName(), errors);
		String lastName = NameRules.clean("lastName", patch.lastName(), errors);
		errors.throwIfAny();
		return onboarding.update(CurrentUser.id(), firstName, lastName,
				patch.licenceGrade() == null ? null : patch.licenceGrade().strip());
	}

	@Operation(operationId = "createDriverDocument",
			summary = "Announce a document and get a URL to PUT the file to; then submit the document")
	@PostMapping("/documents")
	@ResponseStatus(HttpStatus.CREATED)
	DocumentUpload createDocument(@Valid @RequestBody DriverDocumentRequest request) {
		return documents.startUpload(CurrentUser.id(),
				new NewDocument(request.type(), request.vehicleId(), request.contentType(), request.sizeBytes(),
						request.documentNumber(), request.issuedOn(), request.expiresOn()));
	}

	@Operation(operationId = "submitDriverDocument",
			summary = "The file is uploaded: check it and hand it to the reviewers (repeatable)")
	@PostMapping("/documents/{id}/submit")
	DriverDocument submitDocument(@PathVariable UUID id) {
		return documents.submit(CurrentUser.id(), id);
	}

	@Operation(operationId = "submitDriverApplication",
			summary = "Send the application for review; INVALID_STATE (409) while something is missing")
	@PostMapping("/application/submit")
	DriverProfileView submit() {
		return onboarding.submit(CurrentUser.id());
	}

	record DriverApplicationRequest(@NotBlank @Size(max = 40) String operatorType) {
	}

	record DriverProfilePatch(@Schema(types = { "string", "null" }) @Size(max = 256) String firstName,
			@Schema(types = { "string", "null" }) @Size(max = 256) String lastName,
			@Schema(types = { "string", "null" }, description = "As printed on the licence") @Pattern(
					regexp = "^(?=.*[\\p{L}\\p{N}])[\\p{L}\\p{N} ./-]{1,20}$",
					message = "must be 1-20 letters, digits, spaces, dots, slashes or dashes") String licenceGrade) {
	}

	record DriverDocumentRequest(@NotNull DocumentType type,
			@Schema(types = { "string", "null" }, format = "uuid",
					description = "Required for VEHICLE documents, left out for DRIVER documents") UUID vehicleId,
			@NotNull @Schema(allowableValues = { "image/jpeg", "image/png", "application/pdf" }) @Pattern(
					regexp = "^(image/jpeg|image/png|application/pdf)$",
					message = "must be image/jpeg, image/png or application/pdf") String contentType,
			@NotNull @Min(1) @Max(value = DriverDocuments.MAX_BYTES, message = "must be at most 10 MB") Long sizeBytes,
			@Schema(types = { "string", "null" }) @Size(max = 100) String documentNumber,
			@Schema(types = { "string", "null" }, format = "date") LocalDate issuedOn,
			@Schema(types = { "string", "null" }, format = "date", description = "Last valid day") LocalDate expiresOn) {

		/** Leaves out the number. */
		@Override
		public String toString() {
			return "DriverDocumentRequest[type=" + type + "]";
		}

	}

}
