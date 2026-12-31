package com.condoride.api.driver.application;

import java.time.Clock;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.driver.application.DriverEvents.DocumentReviewed;
import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.api.driver.infrastructure.DocumentStore;
import com.condoride.api.driver.infrastructure.DriverPhotoStore;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.platform.storage.ObjectStorage;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The driver's photo for passengers (technical design §8.6): a small picture of the photo an officer approved, never the
 * file itself.
 */
@Service
public class DriverPhotos {

	private static final Logger log = LoggerFactory.getLogger(DriverPhotos.class);

	private final DriverPhotoStore photos;

	private final DocumentStore documents;

	private final DriverProfileStore profiles;

	private final ObjectStorage storage;

	private final TransactionTemplate tx;

	private final Clock clock;

	DriverPhotos(DriverPhotoStore photos, DocumentStore documents, DriverProfileStore profiles, ObjectStorage storage,
			TransactionTemplate tx, Clock clock) {
		this.photos = photos;
		this.documents = documents;
		this.profiles = profiles;
		this.storage = storage;
		this.tx = tx;
		this.clock = clock;
	}

	/** Photo ids by driver id; drivers without a photo to show are left out. */
	public Map<UUID, UUID> shown(Collection<UUID> driverIds) {
		return photos.shown(driverIds);
	}

	/** A JPEG. */
	public byte[] image(UUID photoId) {
		return photos.image(photoId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
	}

	/** If the storage is down, the job makes it later. */
	@ApplicationModuleListener
	void on(DocumentReviewed event) {
		if (event.type() == DocumentType.PHOTO && event.status() == DocumentStatus.APPROVED) {
			make(event.documentId());
		}
	}

	/** Those of which no picture could be made when they were approved. */
	void makeMissing() {
		List<UUID> missing = photos.documentsWithoutPicture();
		for (UUID documentId : missing) {
			try {
				make(documentId);
			}
			catch (RuntimeException ex) {
				log.error("Could not make the picture of document {}", documentId, ex);
			}
		}
	}

	private void make(UUID documentId) {
		VerificationDocument document = documents.find(documentId).orElse(null);
		if (document == null || document.status() != DocumentStatus.APPROVED) {
			return;
		}
		byte[] image = Portrait.of(storage.firstBytes(document.storageKey(), (int) document.sizeBytes())).orElse(null);
		if (image == null) {
			log.warn("No picture can be made of document {}: passengers see the first letter of the name", documentId);
		}
		tx.executeWithoutResult(status -> {
			// The lock of the decisions: a photo replaced, or of an account deleted, in the meantime must not come back.
			boolean leaving = profiles.lock(document.uploadedBy())
				.filter(profile -> profile.status() != DriverStatus.DEACTIVATED)
				.isEmpty();
			if (!leaving && documents.find(documentId).filter(now -> now.status() == DocumentStatus.APPROVED).isPresent()) {
				photos.save(document.uploadedBy(), documentId, UUID.randomUUID(), image, clock.instant());
			}
		});
	}

}
