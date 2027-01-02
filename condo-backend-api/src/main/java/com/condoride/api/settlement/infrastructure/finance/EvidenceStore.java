package com.condoride.api.settlement.infrastructure.finance;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.jooq.settlement.tables.records.TransferEvidenceRecord;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.TableField;
import org.jooq.impl.DSL;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.settlement.Tables.TRANSFER_EVIDENCE;

@Repository
public class EvidenceStore {

	private static final Condition UNUSED = TRANSFER_EVIDENCE.APPROVAL_ID.isNull()
		.and(TRANSFER_EVIDENCE.REFUND_ID.isNull());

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

	/** Whether the refund was recorded by one person or went through a request. */
	public Optional<TransferEvidenceRecord> ofRefund(UUID refundId, UUID approvalId) {
		return approvalId != null ? ofApproval(approvalId)
				: db.selectFrom(TRANSFER_EVIDENCE).where(TRANSFER_EVIDENCE.REFUND_ID.eq(refundId)).fetchOptional();
	}

	/** @return {@code false} when the evidence belongs to something already, or was cleaned up */
	public boolean attach(UUID id, UUID approvalId, String storageKey, Instant now) {
		return attach(id, TRANSFER_EVIDENCE.APPROVAL_ID, approvalId, storageKey, now);
	}

	/** @return like {@link #attach} */
	public boolean attachToRefund(UUID id, UUID refundId, String storageKey, Instant now) {
		return attach(id, TRANSFER_EVIDENCE.REFUND_ID, refundId, storageKey, now);
	}

	private boolean attach(UUID id, TableField<TransferEvidenceRecord, UUID> owner, UUID ownerId, String storageKey,
			Instant now) {
		return db.update(TRANSFER_EVIDENCE)
			.set(owner, ownerId)
			.set(TRANSFER_EVIDENCE.STORAGE_KEY, storageKey)
			.set(TRANSFER_EVIDENCE.ATTACHED_AT, now)
			.where(TRANSFER_EVIDENCE.ID.eq(id))
			.and(UNUSED)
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

	/** Evidence that was never used goes with it. */
	public void forgetUploadObject(UUID id) {
		int unused = db.deleteFrom(TRANSFER_EVIDENCE)
			.where(TRANSFER_EVIDENCE.ID.eq(id))
			.and(UNUSED)
			.execute();
		if (unused == 0) {
			db.update(TRANSFER_EVIDENCE)
				.setNull(TRANSFER_EVIDENCE.UPLOAD_KEY)
				.where(TRANSFER_EVIDENCE.ID.eq(id))
				.execute();
		}
	}

}
