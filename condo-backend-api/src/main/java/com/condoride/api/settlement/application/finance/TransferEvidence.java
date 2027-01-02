package com.condoride.api.settlement.application.finance;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.storage.FileSignatures;
import com.condoride.api.platform.storage.ObjectStorage;
import com.condoride.api.platform.storage.ObjectStorage.PresignedDownload;
import com.condoride.api.platform.storage.ObjectStorage.PresignedUpload;
import com.condoride.api.platform.storage.ObjectStorage.StoredObject;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.api.settlement.application.finance.FinanceCommands.EvidenceRequest;
import com.condoride.api.settlement.application.finance.FinanceViews.EvidenceLink;
import com.condoride.api.settlement.application.finance.FinanceViews.EvidenceUpload;
import com.condoride.api.settlement.application.finance.FinanceViews.EvidenceUploadTarget;
import com.condoride.api.settlement.infrastructure.finance.EvidenceStore;
import com.condoride.jooq.settlement.tables.records.TransferEvidenceRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Receipts for recorded transfers. The browser puts the file at a presigned URL; when the settlement is requested, the
 * file is copied to a key without an upload URL and checked there, so it cannot change after the check.
 *
 * <p>The object store is never called inside a transaction. Logs and the audit trail hold ids only, never a URL.
 */
@Service
public class TransferEvidence {

	private static final Logger log = LoggerFactory.getLogger(TransferEvidence.class);

	/** Long after every upload URL has expired. */
	private static final Duration UPLOAD_RETENTION = Duration.ofDays(1);

	private static final int CLEANUP_BATCH = 1000;

	private final EvidenceStore evidence;

	private final ObjectStorage storage;

	private final RateLimiter rateLimiter;

	private final FinanceProperties properties;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	private final Clock clock;

	TransferEvidence(EvidenceStore evidence, ObjectStorage storage, RateLimiter rateLimiter, FinanceProperties properties,
			AuditTrail audit, TransactionTemplate tx, Clock clock) {
		this.evidence = evidence;
		this.storage = storage;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.audit = audit;
		this.tx = tx;
		this.clock = clock;
	}

	public EvidenceUpload startUpload(UUID staffId, EvidenceRequest request) {
		rateLimiter.hit("finance-evidence:" + staffId, properties.uploadsPerStaff());
		UUID id = Ids.newId();
		String key = "uploads/" + UUID.randomUUID();
		PresignedUpload upload = storage.presignPut(key, request.contentType(), request.sizeBytes(),
				properties.uploadUrlTtl());
		evidence.insert(id, staffId, key, request.contentType(), request.sizeBytes(), now());
		return new EvidenceUpload(id, new EvidenceUploadTarget(upload.url(), upload.headers(), upload.expiresAt()));
	}

	/**
	 * Copies the uploaded file and checks the copy. Call it before the transaction that attaches it, and
	 * {@link #discard} when that fails.
	 */
	CheckedFile check(UUID staffId, UUID evidenceId) {
		TransferEvidenceRecord upload = evidence.find(evidenceId)
			.filter(found -> found.getUploadedBy().equals(staffId))
			.orElseThrow(() -> FieldErrors.of("evidenceId", "unknown evidence"));
		if (upload.getApprovalId() != null || upload.getRefundId() != null) {
			throw used();
		}
		if (upload.getUploadKey() == null) {
			throw notUploaded();
		}
		requireSize(upload, storage.head(upload.getUploadKey()).orElseThrow(TransferEvidence::notUploaded));
		CheckedFile copy = new CheckedFile(evidenceId, "evidence/" + UUID.randomUUID());
		boolean good = false;
		try {
			if (!storage.copy(upload.getUploadKey(), copy.storageKey())) {
				throw notUploaded();
			}
			requireSize(upload, storage.head(copy.storageKey()).orElseThrow(TransferEvidence::notUploaded));
			Optional<String> actual = FileSignatures
				.contentTypeOf(storage.firstBytes(copy.storageKey(), FileSignatures.LENGTH));
			if (!actual.equals(Optional.of(upload.getContentType()))) {
				throw FieldErrors.of("evidenceId", "the file is not a valid " + upload.getContentType());
			}
			good = true;
			return copy;
		}
		finally {
			if (!good) {
				discard(copy);
			}
		}
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void attach(CheckedFile file, UUID approvalId) {
		if (!evidence.attach(file.evidenceId(), approvalId, file.storageKey(), now())) {
			throw used();
		}
	}

	@Transactional(propagation = Propagation.MANDATORY)
	void attachToRefund(CheckedFile file, UUID refundId) {
		if (!evidence.attachToRefund(file.evidenceId(), refundId, file.storageKey(), now())) {
			throw used();
		}
	}

	void discard(CheckedFile file) {
		try {
			storage.delete(file.storageKey());
		}
		catch (ApiException ex) {
			// Logged by the storage adapter. An unreferenced private object stays behind; the answer matters more.
		}
	}

	/** A short-lived link to the evidence of a request. Every call is audited. */
	public EvidenceLink view(UUID staffId, String role, UUID approvalId) {
		return view(evidence.ofApproval(approvalId),
				AuditEntry.staff(staffId, "APPROVAL_EVIDENCE_VIEWED", "APPROVAL", approvalId.toString()).role(role));
	}

	/** Like {@link #view}, of a refund that was sent. @param approvalId of the refund, or {@code null} */
	EvidenceLink viewOfRefund(UUID staffId, String role, UUID refundId, UUID approvalId) {
		return view(evidence.ofRefund(refundId, approvalId),
				AuditEntry.staff(staffId, "REFUND_EVIDENCE_VIEWED", "REFUND", refundId.toString()).role(role));
	}

	private EvidenceLink view(Optional<TransferEvidenceRecord> wanted, AuditEntry entry) {
		TransferEvidenceRecord found = wanted.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		PresignedDownload link = storage.presignGet(found.getStorageKey(), found.getContentType(),
				properties.viewUrlTtl());
		tx.executeWithoutResult(status -> audit.record(entry));
		return new EvidenceLink(link.url(), found.getContentType(), link.expiresAt());
	}

	/** Deletes the objects behind old upload URLs, and evidence that never became part of a request. */
	void cleanUp() {
		int removed = 0;
		List<TransferEvidenceRecord> old = evidence.withUploadObjectCreatedBefore(now().minus(UPLOAD_RETENTION),
				CLEANUP_BATCH);
		for (TransferEvidenceRecord upload : old) {
			try {
				storage.delete(upload.getUploadKey());
				tx.executeWithoutResult(status -> evidence.forgetUploadObject(upload.getId()));
				removed++;
			}
			catch (RuntimeException ex) {
				// One failing object must not stop the others; it is tried again the next day.
				log.error("Could not remove the upload object of evidence {}", upload.getId(), ex);
			}
		}
		if (removed > 0) {
			log.info("{} evidence upload objects removed", removed);
		}
	}

	private static void requireSize(TransferEvidenceRecord upload, StoredObject object) {
		if (object.sizeBytes() != upload.getSizeBytes()) {
			throw FieldErrors.of("evidenceId", "the uploaded file has a different size");
		}
	}

	private static ApiException notUploaded() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.document.notUploaded");
	}

	private static ApiException used() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.finance.evidenceUsed");
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	record CheckedFile(UUID evidenceId, String storageKey) {
	}

}
