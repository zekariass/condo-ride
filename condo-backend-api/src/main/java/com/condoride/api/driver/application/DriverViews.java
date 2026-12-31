package com.condoride.api.driver.application;

import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.domain.OwnerType;
import com.condoride.api.fleet.application.VehicleDetails.AdminVehicle;
import com.condoride.api.fleet.application.VehicleDetails.Vehicle;
import io.swagger.v3.oas.annotations.media.Schema;

/** Responses of the driver and verification endpoints (API specification §2.5, §2.9.2). */
public final class DriverViews {

	private DriverViews() {
	}

	@Schema(name = "OperatorType")
	public record OperatorTypeView(String code, String nameEn, String nameAm, List<String> vehicleCategories,
			List<RequiredDocument> requiredDocuments) {
	}

	@Schema(description = "OWNER_AUTHORISATION is needed only for vehicles with relation AUTHORISED_DRIVER")
	public record RequiredDocument(DocumentType type, OwnerType ownerType, boolean expiryRequired,
			boolean numberRequired) {

		static RequiredDocument of(DocumentType type) {
			return new RequiredDocument(type, type.ownerType(), type.expiryRequired(), type.numberRequired());
		}

	}

	@Schema(name = "DriverProfile")
	public record DriverProfileView(DriverStatus status, String operatorType,
			@Schema(types = { "string", "null" }, format = "uuid", description = "Of GET /v1/driver-photos/{photoId}; absent without a photo") UUID photoId,
			@Schema(types = { "string", "null" }) String firstName,
			@Schema(types = { "string", "null" }) String lastName,
			@Schema(types = { "string", "null" }) String licenceGrade,
			@Schema(types = { "string", "null" }) String reviewNote,
			@Schema(types = { "string", "null" },
					description = "Free text, or 'DOCUMENT_EXPIRED: <document types, comma-separated>'") String suspensionReason,
			@Schema(types = { "string", "null" }, format = "date-time") Instant submittedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant approvedAt, boolean canSubmit,
			@Schema(description = "firstName, lastName, licenceGrade, vehicle or a document type") List<String> missing,
			List<DriverChecklistItem> documents, List<Vehicle> vehicles, List<String> capabilities) {
	}

	public record DriverChecklistItem(DocumentType type, OwnerType ownerType,
			@Schema(types = { "string", "null" }, format = "uuid") UUID vehicleId, boolean required,
			@Schema(nullable = true) DriverDocument document) {
	}

	@Schema(description = "Never carries the document number")
	public record DriverDocument(UUID id, DocumentStatus status,
			@Schema(types = { "string", "null" }, format = "date") LocalDate expiresOn,
			@Schema(types = { "string", "null" }) String rejectionReason,
			@Schema(types = { "string", "null" }, format = "date-time") Instant uploadedAt) {
	}

	public record DocumentUpload(UUID documentId, UploadTarget upload) {
	}

	/** @param headers send exactly these; Content-Length must be the declared size */
	public record UploadTarget(@Schema(allowableValues = "PUT") String method, URI url, Map<String, String> headers,
			Instant expiresAt) {
	}

	@Schema(name = "DriverQueueItem")
	public record QueueItem(UUID id, String name, String phoneMasked, String operatorType, DriverStatus status,
			@Schema(types = { "string", "null" }, format = "date-time") Instant submittedAt, int documentsApproved,
			int documentsRequired, @Schema(nullable = true) QueueVehicle vehicle) {
	}

	@Schema(name = "DriverQueueVehicle")
	public record QueueVehicle(String plate, String categoryCode) {
	}

	public record DriverDetail(UUID id, String name, String phoneMasked, String operatorType, DriverStatus status,
			@Schema(types = { "string", "null" }) String licenceGrade,
			@Schema(types = { "string", "null" }) String reviewNote,
			@Schema(types = { "string", "null" }) String suspensionReason,
			@Schema(types = { "string", "null" }, format = "date-time") Instant submittedAt,
			@Schema(types = { "string", "null" }, format = "date-time") Instant approvedAt, boolean canApprove,
			@Schema(description = "Sentences to show, in the request language") List<String> blockers,
			List<ReviewChecklistItem> documents, List<AdminVehicle> vehicles, List<StatusChange> history) {
	}

	public record ReviewChecklistItem(DocumentType type, OwnerType ownerType,
			@Schema(types = { "string", "null" }, format = "uuid") UUID vehicleId, boolean required,
			@Schema(nullable = true) ReviewDocument document) {
	}

	public record ReviewDocument(UUID id, DocumentStatus status,
			@Schema(types = { "string", "null" }, format = "date") LocalDate expiresOn,
			@Schema(types = { "string", "null" }) String rejectionReason,
			@Schema(types = { "string", "null" }, format = "date-time") Instant uploadedAt,
			@Schema(types = { "string", "null" }) String documentNumber, String contentType,
			@Schema(types = { "string", "null" }, format = "date-time") Instant reviewedAt,
			@Schema(types = { "string", "null" }) String reviewedByName) {

		/** Leaves out the number. */
		@Override
		public String toString() {
			return "ReviewDocument[id=" + id + ", status=" + status + "]";
		}

	}

	@Schema(name = "DriverStatusChange")
	public record StatusChange(@Schema(types = { "string", "null" }) DriverStatus from, DriverStatus to,
			@Schema(types = { "string", "null" }) String reason,
			@Schema(allowableValues = { "STAFF", "USER", "SYSTEM" }) String actorType,
			@Schema(types = { "string", "null" }) String actorName, Instant at) {
	}

	public record DocumentLink(URI url, String contentType, Instant expiresAt) {
	}

}
