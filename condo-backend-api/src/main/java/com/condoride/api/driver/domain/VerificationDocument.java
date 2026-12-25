package com.condoride.api.driver.domain;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * {@code driver.verification_documents}. {@code expiresOn} is the last valid day in Addis Ababa. {@code numberEnc} is
 * the encrypted document number.
 */
public record VerificationDocument(UUID id, OwnerType ownerType, UUID ownerId, UUID uploadedBy, DocumentType type,
		String uploadKey, String storageKey, String contentType, long sizeBytes, byte[] numberEnc, String numberHash,
		LocalDate issuedOn, LocalDate expiresOn, DocumentStatus status, Instant submittedAt, UUID reviewedBy,
		Instant reviewedAt, String rejectionReason, Instant createdAt) {

	public UUID vehicleId() {
		return ownerType == OwnerType.VEHICLE ? ownerId : null;
	}

	/** Approved before this moment: reads as waiting for a review again. */
	public VerificationDocument reopenedIfReviewedBefore(Instant changedAt) {
		if (status != DocumentStatus.APPROVED || changedAt == null || !reviewedAt.isBefore(changedAt)) {
			return this;
		}
		return new VerificationDocument(id, ownerType, ownerId, uploadedBy, type, uploadKey, storageKey, contentType,
				sizeBytes, numberEnc, numberHash, issuedOn, expiresOn, DocumentStatus.PENDING, submittedAt, null, null,
				rejectionReason, createdAt);
	}

	public boolean expiredOn(LocalDate today) {
		return expiresOn != null && expiresOn.isBefore(today);
	}

	/** Approved and still valid. An expired document stops counting at midnight, before the daily job marks it. */
	public boolean inForce(LocalDate today) {
		return status == DocumentStatus.APPROVED && !expiredOn(today);
	}

	/** Good enough to submit an application with. */
	public boolean presentable(LocalDate today) {
		return (status == DocumentStatus.APPROVED || status == DocumentStatus.PENDING) && !expiredOn(today);
	}

	public DocumentStatus statusOn(LocalDate today) {
		return status == DocumentStatus.APPROVED && expiredOn(today) ? DocumentStatus.EXPIRED : status;
	}

	/** Leaves out the number and its hash. */
	@Override
	public String toString() {
		return "VerificationDocument[id=" + id + ", type=" + type + ", status=" + status + "]";
	}

}
