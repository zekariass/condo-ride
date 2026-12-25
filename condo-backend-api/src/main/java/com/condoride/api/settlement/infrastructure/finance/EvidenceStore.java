package com.condoride.api.settlement.infrastructure.finance;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.settlement.tables.records.TransferEvidenceRecord;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.TRANSFER_EVIDENCE;

@Repository
public class EvidenceStore {

	private final DSLContext db;

	EvidenceStore(DSLContext db) {
		this.db = db;
	}

	public void insert(UUID id, UUID uploadedBy, String uploadKey, String contentType, long sizeBytes, Instant now) {
		db.insertInto(TRANSFER_EVIDENCE)
			.set(TRANSFER_EVIDENCE.ID, id)
			.set(TRANSFER_EVIDENCE.UPLOADED_BY, uploadedBy)
			.set(TRANSFER_EVIDENCE.UPLOAD_KEY, uploadKey)
			.set(TRANSFER_EVIDENCE.CONTENT_TYPE, contentType)
			.set(TRANSFER_EVIDENCE.SIZE_BYTES, sizeBytes)
			.set(TRANSFER_EVIDENCE.CREATED_AT, now)
			.execute();
	}

	public Optional<TransferEvidenceRecord> find(UUID id) {
		return db.selectFrom(TRANSFER_EVIDENCE).where(TRANSFER_EVIDENCE.ID.eq(id)).fetchOptional();
	}

	public Optional<TransferEvidenceRecord> ofApproval(UUID approvalId) {
		return db.selectFrom(TRANSFER_EVIDENCE).where(TRANSFER_EVIDENCE.APPROVAL_ID.eq(approvalId)).fetchOptional();
	}

	/** @return {@code false} when the evidence belongs to a request already, or was cleaned up */
	public boolean attach(UUID id, UUID approvalId, String storageKey, Instant now) {
		return db.update(TRANSFER_EVIDENCE)
			.set(TRANSFER_EVIDENCE.APPROVAL_ID, approvalId)
			.set(TRANSFER_EVIDENCE.STORAGE_KEY, storageKey)
			.set(TRANSFER_EVIDENCE.ATTACHED_AT, now)
			.where(TRANSFER_EVIDENCE.ID.eq(id))
			.and(TRANSFER_EVIDENCE.APPROVAL_ID.isNull())
			.execute() == 1;
	}

	/** Two requests with the same reference at the same time: the second waits and then sees the first. */
	public void lockReference(String method, String reference) {
		db.select(DSL.field("pg_advisory_xact_lock(hashtextextended({0}, 0))",
				DSL.val("settlement.transfer:" + method + ":" + reference))).fetch();
	}

	/** Evidence whose upload object can go: its URL is long dead, and the file was copied or never used. */
	public List<TransferEvidenceRecord> withUploadObjectCreatedBefore(Instant cutoff, int limit) {
		return db.selectFrom(TRANSFER_EVIDENCE)
			.where(TRANSFER_EVIDENCE.UPLOAD_KEY.isNotNull())
			.and(TRANSFER_EVIDENCE.CREATED_AT.lt(cutoff))
			.orderBy(TRANSFER_EVIDENCE.CREATED_AT)
			.limit(limit)
			.fetch();
	}

	/** Evidence that never became part of a request goes with it. */
	public void forgetUploadObject(UUID id) {
		int unused = db.deleteFrom(TRANSFER_EVIDENCE)
			.where(TRANSFER_EVIDENCE.ID.eq(id))
			.and(TRANSFER_EVIDENCE.APPROVAL_ID.isNull())
			.execute();
		if (unused == 0) {
			db.update(TRANSFER_EVIDENCE)
				.setNull(TRANSFER_EVIDENCE.UPLOAD_KEY)
				.where(TRANSFER_EVIDENCE.ID.eq(id))
				.execute();
		}
	}

}
