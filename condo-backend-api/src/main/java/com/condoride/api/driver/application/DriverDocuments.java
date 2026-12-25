package com.condoride.api.driver.application;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.condoride.api.driver.application.DriverViews.DocumentUpload;
import com.condoride.api.driver.application.DriverViews.DriverDocument;
import com.condoride.api.driver.application.DriverViews.UploadTarget;
import com.condoride.api.driver.domain.DocumentNumbers;
import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverProfile;
import com.condoride.api.driver.domain.OwnerType;
import com.condoride.api.driver.domain.VerificationDocument;
import com.condoride.api.driver.infrastructure.DocumentStore;
import com.condoride.api.driver.infrastructure.DriverProfileStore;
import com.condoride.api.fleet.application.Vehicles;
import com.condoride.api.fleet.application.Vehicles.Status;
import com.condoride.api.fleet.application.Vehicles.VehicleView;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.storage.FileSignatures;
import com.condoride.api.platform.storage.ObjectStorage;
import com.condoride.api.platform.storage.ObjectStorage.PresignedUpload;
import com.condoride.api.platform.storage.ObjectStorage.StoredObject;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Document uploads by the driver, in two steps: {@link #startUpload} stores the metadata and returns a presigned URL,
 * {@link #submit} checks the file that arrived.
 */
@Service
public class DriverDocuments {

	public static final long MAX_BYTES = 10L * 1024 * 1024;

	/** What a new submission replaces. A still valid APPROVED document stays until its replacement is approved. */
	private static final Set<DocumentStatus> REPLACED_ON_SUBMIT = EnumSet.of(DocumentStatus.AWAITING_UPLOAD,
			DocumentStatus.PENDING, DocumentStatus.REJECTED, DocumentStatus.EXPIRED);

	private final DriverProfileStore profiles;

	private final DocumentStore documents;

	private final OperatorTypes operatorTypes;

	private final Checklists checklists;

	private final Vehicles vehicles;

	private final ObjectStorage storage;

	private final FieldCipher cipher;

	private final RateLimiter rateLimiter;

	private final DriverProperties properties;

	private final TransactionTemplate tx;

	private final Clock clock;

	DriverDocuments(DriverProfileStore profiles, DocumentStore documents, OperatorTypes operatorTypes,
			Checklists checklists, Vehicles vehicles, ObjectStorage storage, FieldCipher cipher, RateLimiter rateLimiter,
			DriverProperties properties, TransactionTemplate tx, Clock clock) {
		this.profiles = profiles;
		this.documents = documents;
		this.operatorTypes = operatorTypes;
		this.checklists = checklists;
		this.vehicles = vehicles;
		this.storage = storage;
		this.cipher = cipher;
		this.rateLimiter = rateLimiter;
		this.properties = properties;
		this.tx = tx;
		this.clock = clock;
	}

	public DocumentUpload startUpload(UUID userId, NewDocument request) {
		rateLimiter.hit("driver-upload:" + userId, properties.uploadsPerDriver());
		return tx.execute(status -> {
			DriverProfile profile = profiles.lock(userId).orElseThrow(DriverOnboarding::notApplied);
			requireUploadsAllowed(profile);
			String number = request.documentNumber() == null || request.documentNumber().isBlank() ? null
					: request.documentNumber().strip();
			validate(profile, request, number);

			UUID id = Ids.newId();
			DocumentType type = request.type();
			String hash = number != null && type.numberRequired()
					? cipher.keyedHash(DocumentNumbers.canonical(number), "driver.document_number:" + type) : null;
			if (hash != null) {
				requireNumberFree(userId, type, hash);
			}
			VerificationDocument document = new VerificationDocument(id, type.ownerType(),
					type.ownerType() == OwnerType.DRIVER ? userId : request.vehicleId(), userId, type,
					"uploads/" + UUID.randomUUID(), null, request.contentType(), request.sizeBytes(),
					number == null ? null : cipher.encrypt(number.getBytes(StandardCharsets.UTF_8), numberContext(id)),
					hash, request.issuedOn(), request.expiresOn(), DocumentStatus.AWAITING_UPLOAD, null, null, null, null,
					clock.instant());
			documents.insert(document);
			documents.supersedeOthers(document, EnumSet.of(DocumentStatus.AWAITING_UPLOAD));
			PresignedUpload upload = storage.presignPut(document.uploadKey(), document.contentType(),
					document.sizeBytes(), properties.uploadUrlTtl());
			return new DocumentUpload(id, new UploadTarget("PUT", upload.url(), upload.headers(), upload.expiresAt()));
		});
	}

	/**
	 * Checks the uploaded file and hands the document to the officers. The file is first copied to a key without an
	 * upload URL and checked there, so it cannot change after the check. Repeating the call is harmless.
	 */
	public DriverDocument submit(UUID userId, UUID documentId) {
		VerificationDocument document = documents.find(documentId)
			.filter(found -> found.uploadedBy().equals(userId))
			.orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		if (document.status() == DocumentStatus.PENDING) {
			return view(document, checklists.today());
		}
		requireAwaitingUpload(document);
		requireUploadsAllowed(profiles.find(userId).orElseThrow(DriverOnboarding::notApplied));

		String storageKey = "documents/" + UUID.randomUUID();
		boolean kept = false;
		try {
			copyAndCheck(document, storageKey);
			VerificationDocument submitted = tx.execute(status -> markSubmitted(userId, documentId, storageKey));
			kept = storageKey.equals(submitted.storageKey());
			return view(submitted, checklists.today());
		}
		finally {
			if (!kept) {
				deleteQuietly(storageKey);
			}
		}
	}

	private void copyAndCheck(VerificationDocument document, String storageKey) {
		StoredObject uploaded = storage.head(document.uploadKey()).orElseThrow(DriverDocuments::notUploaded);
		requireSize(document, uploaded);
		if (!storage.copy(document.uploadKey(), storageKey)) {
			throw notUploaded();
		}
		requireSize(document, storage.head(storageKey).orElseThrow(DriverDocuments::notUploaded));
		Optional<String> actual = FileSignatures.contentTypeOf(storage.firstBytes(storageKey, FileSignatures.LENGTH));
		if (!actual.equals(Optional.of(document.contentType()))) {
			throw FieldErrors.of("contentType", "the file is not a valid " + document.contentType());
		}
	}

	private static void requireSize(VerificationDocument document, StoredObject object) {
		if (object.sizeBytes() > MAX_BYTES) {
			throw FieldErrors.of("sizeBytes", "must be at most 10 MB");
		}
		if (object.sizeBytes() != document.sizeBytes()) {
			throw FieldErrors.of("sizeBytes", "the uploaded file has a different size");
		}
	}

	private VerificationDocument markSubmitted(UUID userId, UUID documentId, String storageKey) {
		DriverProfile profile = profiles.lock(userId).orElseThrow(DriverOnboarding::notApplied);
		VerificationDocument unlocked = documents.find(documentId).orElseThrow();
		if (unlocked.ownerType() == OwnerType.VEHICLE) {
			vehicles.lock(unlocked.ownerId());
		}
		VerificationDocument document = documents.lock(documentId).orElseThrow();
		if (document.status() == DocumentStatus.PENDING) {
			return document;
		}
		requireAwaitingUpload(document);
		requireUploadsAllowed(profile);
		if (document.ownerType() == OwnerType.VEHICLE && ownVehicle(userId, document.ownerId())
			.filter(vehicle -> Checklists.suppliedBy(userId, document.type(), vehicle))
			.isEmpty()) {
			throw new ApiException(ErrorCode.NOT_FOUND);
		}
		if (document.expiredOn(checklists.today())) {
			throw FieldErrors.of("expiresOn", "must not be in the past");
		}
		if (document.numberHash() != null) {
			documents.lockNumber(document.type(), document.numberHash());
			requireNumberFree(userId, document.type(), document.numberHash());
			profiles.setNumberHash(userId, document.type(), document.numberHash());
		}
		documents.supersedeOthers(document, REPLACED_ON_SUBMIT);
		documents.markSubmitted(documentId, storageKey, clock.instant());
		return documents.find(documentId).orElseThrow();
	}

	private void validate(DriverProfile profile, NewDocument request, String number) {
		FieldErrors errors = new FieldErrors();
		DocumentType type = request.type();
		var operatorType = operatorTypes.get(profile.operatorType());
		if (!operatorType.requiredDocuments().contains(type)) {
			errors.add("type", "is not needed for this operator type");
		}
		if (type.ownerType() == OwnerType.DRIVER) {
			if (request.vehicleId() != null) {
				errors.add("vehicleId", "must be left out for this document type");
			}
		}
		else if (request.vehicleId() == null) {
			errors.add("vehicleId", "is required for this document type");
		}
		else {
			Optional<VehicleView> vehicle = ownVehicle(profile.userId(), request.vehicleId());
			if (vehicle.isEmpty()) {
				errors.add("vehicleId", "unknown vehicle");
			}
			else if (!Checklists.suppliedBy(profile.userId(), type, vehicle.get())) {
				errors.add("vehicleId", "only the driver who registered the vehicle can upload this document");
			}
			else if (!operatorType.vehicleCategories().contains(vehicle.get().categoryCode())) {
				errors.add("vehicleId", "this vehicle category does not fit the operator type");
			}
		}
		if (number == null) {
			if (type.numberRequired()) {
				errors.add("documentNumber", "is required for this document type");
			}
		}
		else {
			String problem = DocumentNumbers.problem(number);
			if (problem != null) {
				errors.add("documentNumber", problem);
			}
		}
		LocalDate today = checklists.today();
		if (request.expiresOn() == null) {
			if (type.expiryRequired()) {
				errors.add("expiresOn", "is required for this document type");
			}
		}
		else if (request.expiresOn().isBefore(today)) {
			errors.add("expiresOn", "must not be in the past");
		}
		if (request.issuedOn() != null && request.issuedOn().isAfter(today)) {
			errors.add("issuedOn", "must not be in the future");
		}
		errors.throwIfAny();
	}

	private Optional<VehicleView> ownVehicle(UUID userId, UUID vehicleId) {
		return vehicles.ofDriver(userId)
			.stream()
			.filter(vehicle -> vehicle.id().equals(vehicleId) && vehicle.status() != Status.RETIRED)
			.findFirst();
	}

	/** Says only that the number is taken, not by whom. */
	private void requireNumberFree(UUID userId, DocumentType type, String hash) {
		if (profiles.numberHeldByAnother(userId, type, hash) || documents.numberUsedByAnother(userId, type, hash)) {
			throw FieldErrors.of("documentNumber", "is already used by another driver; contact support if it is yours");
		}
	}

	private static void requireUploadsAllowed(DriverProfile profile) {
		if (!profile.status().acceptsUploads()) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.driver.uploadsClosed");
		}
	}

	private static void requireAwaitingUpload(VerificationDocument document) {
		if (document.status() != DocumentStatus.AWAITING_UPLOAD) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.document.replaced");
		}
	}

	private static ApiException notUploaded() {
		return new ApiException(ErrorCode.INVALID_STATE, "problem.document.notUploaded");
	}

	private void deleteQuietly(String key) {
		try {
			storage.delete(key);
		}
		catch (ApiException ex) {
			// Logged by the storage adapter. An unreferenced private object stays behind; the answer matters more.
		}
	}

	static DriverDocument view(VerificationDocument document, LocalDate today) {
		return new DriverDocument(document.id(), document.statusOn(today), document.expiresOn(),
				document.rejectionReason(), document.submittedAt());
	}

	/** Binds the encrypted number to its row (FieldCipher associated data). */
	static String numberContext(UUID documentId) {
		return "driver.verification_documents.document_number:" + documentId;
	}

	public record NewDocument(DocumentType type, UUID vehicleId, String contentType, long sizeBytes,
			String documentNumber, LocalDate issuedOn, LocalDate expiresOn) {

		/** Leaves out the number. */
		@Override
		public String toString() {
			return "NewDocument[type=" + type + "]";
		}

	}

}
