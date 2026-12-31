package com.condoride.api.driver.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.DriverStatus;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.api.driver.infrastructure.DocumentStore;
import com.condoride.api.driver.infrastructure.DriverPhotoStore;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.logging.Redact;
import com.condoride.api.platform.privacy.DataCopy;
import com.condoride.api.platform.privacy.DataCopy.Chapter;
import com.condoride.api.platform.privacy.DataCopy.Word;
import com.condoride.api.platform.privacy.PersonalData;
import com.condoride.api.platform.storage.ObjectStorage;

import org.springframework.stereotype.Component;

/**
 * Somebody who was never approved leaves nothing behind. Of somebody who drove for Condo Ride the name, the papers and
 * the hashes of the numbers stay for as long as the authority can ask for them (retention period open, D-21): that also
 * keeps a suspended driver from starting anew with the same licence. The picture for passengers goes in any case.
 */
@Component
class DriverPersonalData implements PersonalData {

	private final DriverProfileStore profiles;

	private final DocumentStore documents;

	private final DriverPhotoStore photos;

	private final DriverStatusChanges changes;

	private final ObjectStorage storage;

	private final FieldCipher cipher;

	DriverPersonalData(DriverProfileStore profiles, DocumentStore documents, DriverPhotoStore photos,
			DriverStatusChanges changes,			ObjectStorage storage, FieldCipher cipher) {
		this.profiles = profiles;
		this.documents = documents;
		this.photos = photos;
		this.changes = changes;
		this.storage = storage;
		this.cipher = cipher;
	}

	@Override
	public void erase(UUID userId, Instant now) {
		DriverProfile profile = profiles.lock(userId).orElse(null);
		if (profile == null) {
			return;
		}
		if (profile.status() != DriverStatus.DEACTIVATED) {
			changes.move(profile, DriverStatus.DEACTIVATED, null, Actor.system());
		}
		photos.delete(userId);
		if (profile.approvedAt() != null) {
			return;
		}
		List<VerificationDocument> papers = documents.uploadedBy(userId);
		// Files first: without the rows nobody would know any more which files to delete. A deleted one is no error, so
		// that a second attempt gets through.
		papers.stream()
			.flatMap(paper -> Stream.of(paper.uploadKey(), paper.storageKey()))
			.filter(key -> key != null)
			.forEach(storage::delete);
		documents.delete(papers.stream().map(VerificationDocument::id).toList());
		profiles.forget(userId);
	}

	@Override
	public void copyTo(UUID userId, DataCopy copy) {
		profiles.find(userId)
			.ifPresent(profile -> copy
				.table(Chapter.DRIVER, "firstName", "lastName", "operatorType", "status", "licenceGrade", "submittedAt",
						"approvedAt", "note")
				.row(profile.firstName(), profile.lastName(), new Word(profile.operatorType()), profile.status(),
						profile.licenceGrade(), profile.submittedAt(), profile.approvedAt(),
						profile.suspensionReason() != null ? profile.suspensionReason() : profile.reviewNote()));
		var rows = copy.table(Chapter.DOCUMENTS, "document", "number", "status", "issuedOn", "expiresOn", "uploadedAt", "note");
		documents.uploadedBy(userId)
			.forEach(paper -> rows.row(paper.type(), number(paper), paper.status(), paper.issuedOn(), paper.expiresOn(),
					paper.createdAt(), paper.rejectionReason()));
	}

	/** The end of it is enough to recognise it: the page may travel far. */
	private String number(VerificationDocument paper) {
		return paper.numberEnc() == null ? null : Redact.lastFour(new String(
				cipher.decrypt(paper.numberEnc(), DriverDocuments.numberContext(paper.id())), StandardCharsets.UTF_8));
	}

}
