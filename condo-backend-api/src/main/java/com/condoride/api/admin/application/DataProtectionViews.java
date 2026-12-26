package com.condoride.api.admin.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.admin.application.ApprovalViews.StaffReference;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Request and response shapes of the data-protection endpoints (API specification §2.9.16). */
public final class DataProtectionViews {

	private DataProtectionViews() {
	}

	@Schema(name = "DataRequestKind")
	public enum RequestKind {

		/** A copy of the data, or what is kept about the person. */
		COPY, CORRECTION, DELETION,
		/** Against using the data for something, or against a decision that a program made. */
		OBJECTION, OTHER

	}

	@Schema(name = "DataRequestStatus")
	public enum RequestStatus {

		OPEN, DONE, REFUSED

	}

	/** @param dueOn answer until this day in Addis Ababa, included */
	@Schema(name = "DataRequest")
	public record DataRequest(UUID id, RequestKind kind, LocalDate receivedOn, LocalDate dueOn,
			@Schema(types = { "string", "null" }) String caseCode, String summary, RequestStatus status,
			@Schema(types = { "string", "null" }, description = "What was done, or why not") String outcome,
			StaffReference createdBy, Instant createdAt, @Schema(nullable = true) StaffReference closedBy,
			@Schema(types = { "string", "null" }, format = "date-time") Instant closedAt) {
	}

	@Schema(name = "NewDataRequest")
	public record NewDataRequest(@NotNull RequestKind kind,
			@Schema(description = "A day in Addis Ababa, not in the future") @NotNull LocalDate receivedOn,
			@Schema(types = { "string", "null" }, description = "Of the support request, when it came that way",
					example = "SC-7F2KD") @Pattern(regexp = "SC-[A-Z0-9]{5}") String caseCode,
			@Schema(description = "Without phone and ID numbers") @NotBlank @Size(max = 500) String summary) {
	}

	@Schema(name = "DataRequestAnswer")
	public record DataRequestAnswer(@Schema(allowableValues = { "DONE", "REFUSED" }) @NotNull RequestStatus status,
			@Schema(description = "What was done, or why not") @NotBlank @Size(max = 1000) String outcome) {
	}

	/** @param tellBy until when the authority and the people have to know */
	@Schema(name = "DataBreach")
	public record DataBreach(UUID id, Instant knownSince, Instant tellBy, String whatHappened, String affected,
			@Schema(types = { "string", "null" }) String measures,
			@Schema(types = { "string", "null" }, format = "date-time") Instant authorityToldAt,
			@Schema(types = { "string", "null" }) String authorityNotTold,
			@Schema(types = { "string", "null" }, format = "date-time") Instant peopleToldAt,
			@Schema(types = { "string", "null" }) String peopleNotTold, StaffReference createdBy, Instant createdAt,
			@Schema(nullable = true) StaffReference closedBy,
			@Schema(types = { "string", "null" }, format = "date-time") Instant closedAt, int version) {
	}

	/**
	 * The whole entry, also when it changes.
	 *
	 * @param authorityNotTold why not; not together with {@code authorityToldAt}
	 */
	@Schema(name = "DataBreachEntry")
	public record DataBreachEntry(@NotNull Instant knownSince, @NotBlank @Size(max = 1000) String whatHappened,
			@Schema(description = "Which data, and of how many people") @NotBlank @Size(max = 1000) String affected,
			@Schema(types = { "string", "null" }) @Size(max = 2000) String measures,
			@Schema(types = { "string", "null" }, format = "date-time") Instant authorityToldAt,
			@Schema(types = { "string", "null" }) @Size(max = 500) String authorityNotTold,
			@Schema(types = { "string", "null" }, format = "date-time") Instant peopleToldAt,
			@Schema(types = { "string", "null" }) @Size(max = 500) String peopleNotTold) {
	}

}
