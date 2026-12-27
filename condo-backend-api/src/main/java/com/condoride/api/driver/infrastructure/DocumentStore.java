package com.condoride.api.driver.infrastructure;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.OwnerType;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.jooq.driver.tables.records.VerificationDocumentsRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.driver.Tables.DOCUMENT_REMINDERS;
import static com.condoride.jooq.driver.Tables.VERIFICATION_DOCUMENTS;

@Repository
public class DocumentStore {

	private final DSLContext db;

	DocumentStore(DSLContext db) {
		this.db = db;
	}

	public void insert(VerificationDocument document) {
		db.insertInto(VERIFICATION_DOCUMENTS)
			.set(VERIFICATION_DOCUMENTS.ID, document.id())
			.set(VERIFICATION_DOCUMENTS.OWNER_TYPE, document.ownerType().name())
			.set(VERIFICATION_DOCUMENTS.OWNER_ID, document.ownerId())
			.set(VERIFICATION_DOCUMENTS.UPLOADED_BY, document.uploadedBy())
			.set(VERIFICATION_DOCUMENTS.DOCUMENT_TYPE, document.type().name())
			.set(VERIFICATION_DOCUMENTS.UPLOAD_KEY, document.uploadKey())
			.set(VERIFICATION_DOCUMENTS.CONTENT_TYPE, document.contentType())
			.set(VERIFICATION_DOCUMENTS.SIZE_BYTES, document.sizeBytes())
			.set(VERIFICATION_DOCUMENTS.DOCUMENT_NUMBER_ENC, document.numberEnc())
			.set(VERIFICATION_DOCUMENTS.DOCUMENT_NUMBER_HASH, document.numberHash())
			.set(VERIFICATION_DOCUMENTS.ISSUED_ON, document.issuedOn())
			.set(VERIFICATION_DOCUMENTS.EXPIRES_ON, document.expiresOn())
			.set(VERIFICATION_DOCUMENTS.STATUS, document.status().name())
			.set(VERIFICATION_DOCUMENTS.CREATED_AT, document.createdAt())
			.execute();
	}

	public Optional<VerificationDocument> find(UUID id) {
		return db.selectFrom(VERIFICATION_DOCUMENTS)
			.where(VERIFICATION_DOCUMENTS.ID.eq(id))
			.fetchOptional(DocumentStore::toDocument);
	}

	/** Take the uploader's profile lock, then the vehicle's (fleet), and then this one, always in that order. */
	public Optional<VerificationDocument> lock(UUID id) {
		return db.selectFrom(VERIFICATION_DOCUMENTS)
			.where(VERIFICATION_DOCUMENTS.ID.eq(id))
			.forUpdate()
			.fetchOptional(DocumentStore::toDocument);
	}

	/** Two drivers submitting the same number at the same time: the second waits and then sees the first. */
	public void lockNumber(DocumentType type, String hash) {
		db.select(DSL.field("pg_advisory_xact_lock(hashtextextended({0}, 0))",
				DSL.val("driver.document-number:" + type + ":" + hash))).fetch();
	}

	/** Everything except superseded documents of these drivers and vehicles, oldest first. */
	public List<VerificationDocument> current(Collection<UUID> driverIds, Collection<UUID> vehicleIds) {
		return current(owner(OwnerType.DRIVER, driverIds).or(owner(OwnerType.VEHICLE, vehicleIds)));
	}

	public List<VerificationDocument> currentOfVehicle(UUID vehicleId) {
		return current(owner(OwnerType.VEHICLE, List.of(vehicleId)));
	}

	private List<VerificationDocument> current(Condition owner) {
		return db.selectFrom(VERIFICATION_DOCUMENTS)
			.where(owner)
			.and(VERIFICATION_DOCUMENTS.STATUS.ne(DocumentStatus.SUPERSEDED.name()))
			.orderBy(VERIFICATION_DOCUMENTS.CREATED_AT, VERIFICATION_DOCUMENTS.ID)
			.fetch(DocumentStore::toDocument);
	}

	/** Supersedes the other documents of the same owner and type that are in one of these states. */
	public void supersedeOthers(VerificationDocument document, Collection<DocumentStatus> states) {
		db.update(VERIFICATION_DOCUMENTS)
			.set(VERIFICATION_DOCUMENTS.STATUS, DocumentStatus.SUPERSEDED.name())
			.where(owner(document.ownerType(), List.of(document.ownerId())))
			.and(VERIFICATION_DOCUMENTS.DOCUMENT_TYPE.eq(document.type().name()))
			.and(document.type().personal() ? VERIFICATION_DOCUMENTS.UPLOADED_BY.eq(document.uploadedBy())
					: DSL.noCondition())
			.and(VERIFICATION_DOCUMENTS.ID.ne(document.id()))
			.and(VERIFICATION_DOCUMENTS.STATUS.in(states.stream().map(Enum::name).toList()))
			.execute();
	}

	/** Whatever their state, oldest first. */
	public List<VerificationDocument> uploadedBy(UUID driverId) {
		return db.selectFrom(VERIFICATION_DOCUMENTS)
			.where(VERIFICATION_DOCUMENTS.UPLOADED_BY.eq(driverId))
			.orderBy(VERIFICATION_DOCUMENTS.CREATED_AT, VERIFICATION_DOCUMENTS.ID)
			.fetch(DocumentStore::toDocument);
	}

	/** Their files have to be deleted before. */
	public void delete(Collection<UUID> ids) {
		db.deleteFrom(DOCUMENT_REMINDERS).where(DOCUMENT_REMINDERS.DOCUMENT_ID.in(ids)).execute();
		db.deleteFrom(VERIFICATION_DOCUMENTS).where(VERIFICATION_DOCUMENTS.ID.in(ids)).execute();
	}

	public void markSubmitted(UUID id, String storageKey, Instant now) {
		db.update(VERIFICATION_DOCUMENTS)
			.set(VERIFICATION_DOCUMENTS.STATUS, DocumentStatus.PENDING.name())
			.set(VERIFICATION_DOCUMENTS.STORAGE_KEY, storageKey)
			.set(VERIFICATION_DOCUMENTS.SUBMITTED_AT, now)
			.where(VERIFICATION_DOCUMENTS.ID.eq(id))
			.execute();
	}

	/** @param rejectionReason {@code null} for an approval */
	public void markReviewed(UUID id, DocumentStatus status, LocalDate expiresOn, String rejectionReason, UUID staffId,
			Instant now) {
		db.update(VERIFICATION_DOCUMENTS)
			.set(VERIFICATION_DOCUMENTS.STATUS, status.name())
			.set(VERIFICATION_DOCUMENTS.EXPIRES_ON, expiresOn)
			.set(VERIFICATION_DOCUMENTS.REJECTION_REASON, rejectionReason)
			.set(VERIFICATION_DOCUMENTS.REVIEWED_BY, staffId)
			.set(VERIFICATION_DOCUMENTS.REVIEWED_AT, now)
			.where(VERIFICATION_DOCUMENTS.ID.eq(id))
			.execute();
	}

	public void markExpired(UUID id) {
		db.update(VERIFICATION_DOCUMENTS)
			.set(VERIFICATION_DOCUMENTS.STATUS, DocumentStatus.EXPIRED.name())
			.where(VERIFICATION_DOCUMENTS.ID.eq(id))
			.execute();
	}

	public boolean numberUsedByAnother(UUID driverId, DocumentType type, String hash) {
		return db.fetchExists(VERIFICATION_DOCUMENTS,
				VERIFICATION_DOCUMENTS.DOCUMENT_TYPE.eq(type.name())
					.and(VERIFICATION_DOCUMENTS.DOCUMENT_NUMBER_HASH.eq(hash))
					.and(VERIFICATION_DOCUMENTS.UPLOADED_BY.ne(driverId))
					.and(VERIFICATION_DOCUMENTS.STATUS.in(DocumentStatus.PENDING.name(), DocumentStatus.APPROVED.name())));
	}

	public List<UUID> approvedExpiredBefore(LocalDate today) {
		return db.select(VERIFICATION_DOCUMENTS.ID)
			.from(VERIFICATION_DOCUMENTS)
			.where(VERIFICATION_DOCUMENTS.STATUS.eq(DocumentStatus.APPROVED.name()))
			.and(VERIFICATION_DOCUMENTS.EXPIRES_ON.lt(today))
			.orderBy(VERIFICATION_DOCUMENTS.ID)
			.fetch(VERIFICATION_DOCUMENTS.ID);
	}

	public List<VerificationDocument> approvedExpiringBetween(LocalDate from, LocalDate to) {
		return db.selectFrom(VERIFICATION_DOCUMENTS)
			.where(VERIFICATION_DOCUMENTS.STATUS.eq(DocumentStatus.APPROVED.name()))
			.and(VERIFICATION_DOCUMENTS.EXPIRES_ON.between(from, to))
			.orderBy(VERIFICATION_DOCUMENTS.ID)
			.fetch(DocumentStore::toDocument);
	}

	/** @return {@code false} when this reminder was recorded before */
	public boolean recordReminder(UUID documentId, int daysBefore, Instant now) {
		return db.insertInto(DOCUMENT_REMINDERS)
			.set(DOCUMENT_REMINDERS.DOCUMENT_ID, documentId)
			.set(DOCUMENT_REMINDERS.DAYS_BEFORE, (short) daysBefore)
			.set(DOCUMENT_REMINDERS.RECORDED_AT, now)
			.onConflictDoNothing()
			.execute() == 1;
	}

	/** Documents whose upload object can go: the presigned URL is long dead and the file was copied or abandoned. */
	public List<VerificationDocument> withUploadObjectCreatedBefore(Instant cutoff) {
		return db.selectFrom(VERIFICATION_DOCUMENTS)
			.where(VERIFICATION_DOCUMENTS.UPLOAD_KEY.isNotNull())
			.and(VERIFICATION_DOCUMENTS.CREATED_AT.lt(cutoff))
			.orderBy(VERIFICATION_DOCUMENTS.CREATED_AT)
			.limit(5000)
			.fetch(DocumentStore::toDocument);
	}

	/** An upload that was never submitted is given up at the same time. */
	public void forgetUploadObject(UUID id) {
		db.update(VERIFICATION_DOCUMENTS)
			.set(VERIFICATION_DOCUMENTS.STATUS,
					DSL.when(VERIFICATION_DOCUMENTS.STATUS.eq(DocumentStatus.AWAITING_UPLOAD.name()),
							DocumentStatus.SUPERSEDED.name())
						.otherwise(VERIFICATION_DOCUMENTS.STATUS))
			.setNull(VERIFICATION_DOCUMENTS.UPLOAD_KEY)
			.where(VERIFICATION_DOCUMENTS.ID.eq(id))
			.execute();
	}

	private static Condition owner(OwnerType type, Collection<UUID> ids) {
		return VERIFICATION_DOCUMENTS.OWNER_TYPE.eq(type.name()).and(VERIFICATION_DOCUMENTS.OWNER_ID.in(ids));
	}

	private static VerificationDocument toDocument(VerificationDocumentsRecord row) {
		return new VerificationDocument(row.getId(), OwnerType.valueOf(row.getOwnerType()), row.getOwnerId(),
				row.getUploadedBy(), DocumentType.valueOf(row.getDocumentType()), row.getUploadKey(),
				row.getStorageKey(), row.getContentType(), row.getSizeBytes(), row.getDocumentNumberEnc(),
				row.getDocumentNumberHash(), row.getIssuedOn(), row.getExpiresOn(),
				DocumentStatus.valueOf(row.getStatus()), row.getSubmittedAt(), row.getReviewedBy(),
				row.getReviewedAt(), row.getRejectionReason(), row.getCreatedAt());
	}

}
