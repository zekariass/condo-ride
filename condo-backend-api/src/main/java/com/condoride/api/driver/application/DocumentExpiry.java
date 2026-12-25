package com.condoride.api.driver.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.driver.application.DriverEvents.DocumentExpired;
import com.condoride.api.driver.application.DriverEvents.DocumentExpiring;
import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.domain.OwnerType;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.api.driver.infrastructure.DocumentStore;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.storage.ObjectStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The daily document round. Each item has its own transaction and only acts on what it finds, so the round can be
 * repeated, or resumed after a crash, without doing anything twice.
 */
@Service
class DocumentExpiry {

	/** Prefix of {@code suspensionReason}; the document types follow, comma-separated. */
	static final String REASON = "DOCUMENT_EXPIRED: ";

	/** Reminders go out this many days ahead (product requirements §15.1), nearest first. */
	private static final List<Integer> REMINDER_DAYS = List.of(3, 14, 30);

	private static final Duration UPLOAD_RETENTION = Duration.ofHours(24);

	private static final Logger log = LoggerFactory.getLogger(DocumentExpiry.class);

	private final DriverProfileStore profiles;

	private final DocumentStore documents;

	private final Vehicles vehicles;

	private final Checklists checklists;

	private final DriverStatusChanges statusChanges;

	private final ObjectStorage storage;

	private final AuditTrail audit;

	private final ApplicationEventPublisher events;

	private final TransactionTemplate tx;

	private final Clock clock;

	DocumentExpiry(DriverProfileStore profiles, DocumentStore documents, Vehicles vehicles, Checklists checklists,
			DriverStatusChanges statusChanges, ObjectStorage storage, AuditTrail audit,
			ApplicationEventPublisher events, TransactionTemplate tx, Clock clock) {
		this.profiles = profiles;
		this.documents = documents;
		this.vehicles = vehicles;
		this.checklists = checklists;
		this.statusChanges = statusChanges;
		this.storage = storage;
		this.audit = audit;
		this.events = events;
		this.tx = tx;
		this.clock = clock;
	}

	void run() {
		LocalDate today = checklists.today();
		int expired = count("expire document", documents.approvedExpiredBefore(today), id -> expire(id, today));
		// Every approved driver is checked, not only the owners of the documents above: a vehicle can have several
		// drivers, and a round that stopped half-way is completed by the next one.
		int suspended = count("check driver", profiles.idsByStatus(DriverStatus.APPROVED), this::suspendIfExpired);
		Map<UUID, VerificationDocument> expiring = documents
			.approvedExpiringBetween(today, today.plusDays(REMINDER_DAYS.getLast()))
			.stream()
			.collect(Collectors.toMap(VerificationDocument::id, document -> document));
		int reminders = count("remind about document", List.copyOf(expiring.keySet()),
				id -> remind(expiring.get(id), today));
		Map<UUID, VerificationDocument> uploads = documents
			.withUploadObjectCreatedBefore(clock.instant().minus(UPLOAD_RETENTION))
			.stream()
			.collect(Collectors.toMap(VerificationDocument::id, document -> document));
		int purged = count("purge upload", List.copyOf(uploads.keySet()), id -> purgeUpload(uploads.get(id)));
		if (expired + suspended + reminders + purged > 0) {
			log.info("Documents: {} expired, {} drivers suspended, {} reminders, {} upload objects removed", expired,
					suspended, reminders, purged);
		}
	}

	private boolean expire(UUID documentId, LocalDate today) {
		return tx.execute(status -> {
			VerificationDocument unlocked = documents.find(documentId).orElseThrow();
			profiles.lock(unlocked.uploadedBy());
			if (unlocked.ownerType() == OwnerType.VEHICLE) {
				vehicles.lock(unlocked.ownerId());
			}
			VerificationDocument document = documents.lock(documentId).orElseThrow();
			if (document.status() != DocumentStatus.APPROVED || !document.expiredOn(today)) {
				return false;
			}
			documents.markExpired(documentId);
			events.publishEvent(new DocumentExpired(Ids.newId(), documentId, document.uploadedBy(), document.vehicleId(),
					document.type(), document.expiresOn(), clock.instant()));
			return true;
		});
	}

	/**
	 * Suspends an approved driver when a required driver document has expired, or when expired vehicle documents leave
	 * no vehicle to drive. A driver with a second, valid vehicle keeps working.
	 */
	private boolean suspendIfExpired(UUID driverId) {
		return tx.execute(status -> {
			DriverProfile profile = profiles.lock(driverId).orElseThrow();
			if (profile.status() != DriverStatus.APPROVED) {
				return false;
			}
			List<DocumentType> causes = checklists.of(profile).suspendingExpiries();
			if (causes.isEmpty()) {
				return false;
			}
			String reason = REASON + causes.stream().map(Enum::name).collect(Collectors.joining(","));
			statusChanges.move(profile, DriverStatus.SUSPENDED, reason, Actor.system());
			audit.record(Actor.system()
				.entry("DRIVER_SUSPENDED", "DRIVER", driverId)
				.before(Map.of("status", DriverStatus.APPROVED))
				.after(Map.of("status", DriverStatus.SUSPENDED))
				.reason(reason));
			return true;
		});
	}

	/** Records the nearest due reminder only: after a gap the driver gets one message, not three. */
	private boolean remind(VerificationDocument document, LocalDate today) {
		int daysLeft = (int) ChronoUnit.DAYS.between(today, document.expiresOn());
		int reminder = REMINDER_DAYS.stream().filter(days -> daysLeft <= days).findFirst().orElseThrow();
		return tx.execute(status -> {
			Instant now = clock.instant();
			if (!documents.recordReminder(document.id(), reminder, now)) {
				return false;
			}
			events.publishEvent(new DocumentExpiring(Ids.newId(), document.id(), document.uploadedBy(),
					document.vehicleId(), document.type(), document.expiresOn(), daysLeft, reminder, now));
			return true;
		});
	}

	private boolean purgeUpload(VerificationDocument document) {
		storage.delete(document.uploadKey());
		documents.forgetUploadObject(document.id());
		return true;
	}

	/** One failing item must not stop the others; it is tried again the next day. */
	private static int count(String what, List<UUID> ids, Predicate<UUID> action) {
		int done = 0;
		for (UUID id : ids) {
			try {
				if (action.test(id)) {
					done++;
				}
			}
			catch (RuntimeException ex) {
				log.error("Could not {} {}", what, id, ex);
			}
		}
		return done;
	}

}
