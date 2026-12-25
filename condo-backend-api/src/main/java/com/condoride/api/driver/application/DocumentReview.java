package com.condoride.api.driver.application;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.driver.application.DriverEvents.DocumentReviewed;
import com.condoride.api.driver.application.DriverViews.DocumentLink;
import com.condoride.api.driver.application.DriverViews.DriverDocument;
import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.OwnerType;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.api.driver.infrastructure.DocumentStore;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.storage.ObjectStorage;
import com.condoride.api.platform.storage.ObjectStorage.PresignedDownload;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** Officers look at single documents and approve or reject them (API specification §2.9.2). */
@Service
public class DocumentReview {

	private static final Set<DocumentStatus> REPLACED_ON_APPROVAL = EnumSet.of(DocumentStatus.APPROVED,
			DocumentStatus.EXPIRED, DocumentStatus.REJECTED);

	private final DriverProfileStore profiles;

	private final DocumentStore documents;

	private final Vehicles vehicles;

	private final Checklists checklists;

	private final ObjectStorage storage;

	private final DriverProperties properties;

	private final AuditTrail audit;

	private final ApplicationEventPublisher events;

	private final TransactionTemplate tx;

	private final Clock clock;

	DocumentReview(DriverProfileStore profiles, DocumentStore documents, Vehicles vehicles, Checklists checklists,
			ObjectStorage storage, DriverProperties properties, AuditTrail audit, ApplicationEventPublisher events,
			TransactionTemplate tx, Clock clock) {
		this.profiles = profiles;
		this.documents = documents;
		this.vehicles = vehicles;
		this.checklists = checklists;
		this.storage = storage;
		this.properties = properties;
		this.audit = audit;
		this.events = events;
		this.tx = tx;
		this.clock = clock;
	}

	/** A short-lived link to the file. Every call is audited. */
	public DocumentLink view(Actor actor, UUID documentId) {
		return tx.execute(status -> {
			VerificationDocument document = documents.find(documentId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (document.storageKey() == null) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.document.notUploaded");
			}
			PresignedDownload link = storage.presignGet(document.storageKey(), document.contentType(),
					properties.viewUrlTtl());
			audit.record(actor.entry("DRIVER_DOCUMENT_VIEWED", "DRIVER_DOCUMENT", documentId)
				.after(auditView(document, document.status(), document.expiresOn())));
			return new DocumentLink(link.url(), document.contentType(), link.expiresAt());
		});
	}

	/** @param expiresOn corrects what the driver typed; {@code null} keeps it */
	public DriverDocument approve(Actor actor, UUID documentId, LocalDate expiresOn) {
		return decide(actor, documentId, EnumSet.of(DocumentStatus.PENDING), DocumentStatus.APPROVED, expiresOn, null);
	}

	/** Also works on an approved document, to correct a mistake; the driver's capabilities change at once. */
	public DriverDocument reject(Actor actor, UUID documentId, String reason) {
		return decide(actor, documentId, EnumSet.of(DocumentStatus.PENDING, DocumentStatus.APPROVED),
				DocumentStatus.REJECTED, null, reason);
	}

	private DriverDocument decide(Actor actor, UUID documentId, Set<DocumentStatus> from, DocumentStatus to,
			LocalDate correctedExpiry, String reason) {
		return tx.execute(status -> {
			VerificationDocument unlocked = documents.find(documentId)
				.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			DriverProfile driver = profiles.lock(unlocked.uploadedBy()).orElseThrow();
			Instant detailsChangedAt = unlocked.ownerType() == OwnerType.VEHICLE
					? vehicles.lock(unlocked.ownerId()).map(VehicleView::detailsChangedAt).orElse(null) : null;
			VerificationDocument before = documents.lock(documentId)
				.orElseThrow()
				.reopenedIfReviewedBefore(detailsChangedAt);
			if (!driver.status().documentsReviewable()) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.document.driverNotUnderReview", driver.status());
			}
			LocalDate today = checklists.today();
			if (!from.contains(before.status())) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.document.alreadyDecided",
						before.statusOn(today));
			}
			LocalDate expiresOn = correctedExpiry == null ? before.expiresOn() : correctedExpiry;
			if (to == DocumentStatus.APPROVED) {
				requireValidExpiry(before, expiresOn, today);
				documents.supersedeOthers(before, REPLACED_ON_APPROVAL);
			}
			Instant now = clock.instant();
			documents.markReviewed(documentId, to, expiresOn, reason, actor.id(), now);
			VerificationDocument after = documents.find(documentId).orElseThrow();
			audit.record(actor
				.entry(to == DocumentStatus.APPROVED ? "DRIVER_DOCUMENT_APPROVED" : "DRIVER_DOCUMENT_REJECTED",
						"DRIVER_DOCUMENT", documentId)
				.before(auditView(before, before.status(), before.expiresOn()))
				.after(auditView(after, after.status(), after.expiresOn()))
				.reason(reason));
			events.publishEvent(new DocumentReviewed(Ids.newId(), documentId, after.uploadedBy(), after.vehicleId(),
					after.type(), to, now));
			return DriverDocuments.view(after, today);
		});
	}

	private static void requireValidExpiry(VerificationDocument document, LocalDate expiresOn, LocalDate today) {
		if (expiresOn == null) {
			if (document.type().expiryRequired()) {
				throw FieldErrors.of("expiresOn", "is required for this document type");
			}
			return;
		}
		if (expiresOn.isBefore(today)) {
			throw FieldErrors.of("expiresOn", "the document has expired");
		}
		if (document.issuedOn() != null && expiresOn.isBefore(document.issuedOn())) {
			throw FieldErrors.of("expiresOn", "must not be before the issue date");
		}
	}

	/** For the audit log: no document number, only that this document was touched. */
	private static Map<String, Object> auditView(VerificationDocument document, DocumentStatus status,
			LocalDate expiresOn) {
		Map<String, Object> view = new LinkedHashMap<>();
		view.put("type", document.type());
		view.put("status", status);
		view.put("driverId", document.uploadedBy());
		if (document.vehicleId() != null) {
			view.put("vehicleId", document.vehicleId());
		}
		if (expiresOn != null) {
			view.put("expiresOn", expiresOn.toString());
		}
		return view;
	}

}
