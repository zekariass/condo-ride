package com.condoride.api.driver.infrastructure;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverStatus;
import org.jooq.Condition;
import org.jooq.DSLContext;

import org.springframework.stereotype.Repository;

import static com.condoride.jooq.driver.Tables.DRIVER_PHOTOS;
import static com.condoride.jooq.driver.Tables.DRIVER_PROFILES;
import static com.condoride.jooq.driver.Tables.VERIFICATION_DOCUMENTS;

/** {@code driver.driver_photos}: the picture of a driver that passengers see. */
@Repository
public class DriverPhotoStore {

	/** Asked every time: a photo that is rejected or replaced, or whose driver may not drive, is gone at once. */
	private static final Condition SHOWN = VERIFICATION_DOCUMENTS.STATUS.eq(DocumentStatus.APPROVED.name())
		.and(DRIVER_PROFILES.VERIFICATION_STATUS.eq(DriverStatus.APPROVED.name()))
		.and(DRIVER_PHOTOS.IMAGE.isNotNull());

	private final DSLContext db;

	DriverPhotoStore(DSLContext db) {
		this.db = db;
	}

	/** Photo ids by driver id, for those who have one to show. */
	public Map<UUID, UUID> shown(Collection<UUID> driverIds) {
		return driverIds.isEmpty() ? Map.of()
				: db.select(DRIVER_PHOTOS.DRIVER_ID, DRIVER_PHOTOS.PHOTO_ID)
					.from(DRIVER_PHOTOS)
					.join(VERIFICATION_DOCUMENTS)
					.on(VERIFICATION_DOCUMENTS.ID.eq(DRIVER_PHOTOS.DOCUMENT_ID))
					.join(DRIVER_PROFILES)
					.on(DRIVER_PROFILES.USER_ID.eq(DRIVER_PHOTOS.DRIVER_ID))
					.where(DRIVER_PHOTOS.DRIVER_ID.in(driverIds))
					.and(SHOWN)
					.fetchMap(DRIVER_PHOTOS.DRIVER_ID, DRIVER_PHOTOS.PHOTO_ID);
	}

	public Optional<byte[]> image(UUID photoId) {
		return db.select(DRIVER_PHOTOS.IMAGE)
			.from(DRIVER_PHOTOS)
			.join(VERIFICATION_DOCUMENTS)
			.on(VERIFICATION_DOCUMENTS.ID.eq(DRIVER_PHOTOS.DOCUMENT_ID))
			.join(DRIVER_PROFILES)
			.on(DRIVER_PROFILES.USER_ID.eq(DRIVER_PHOTOS.DRIVER_ID))
			.where(DRIVER_PHOTOS.PHOTO_ID.eq(photoId))
			.and(SHOWN)
			.fetchOptional(DRIVER_PHOTOS.IMAGE);
	}

	/** Approved photos of which no picture was made yet. The papers of a deleted account stay, its picture does not. */
	public List<UUID> documentsWithoutPicture() {
		return db.select(VERIFICATION_DOCUMENTS.ID)
			.from(VERIFICATION_DOCUMENTS)
			.leftJoin(DRIVER_PHOTOS)
			.on(DRIVER_PHOTOS.DOCUMENT_ID.eq(VERIFICATION_DOCUMENTS.ID))
			.join(DRIVER_PROFILES)
			.on(DRIVER_PROFILES.USER_ID.eq(VERIFICATION_DOCUMENTS.UPLOADED_BY))
			.where(VERIFICATION_DOCUMENTS.DOCUMENT_TYPE.eq(DocumentType.PHOTO.name()))
			.and(VERIFICATION_DOCUMENTS.STATUS.eq(DocumentStatus.APPROVED.name()))
			.and(DRIVER_PHOTOS.DOCUMENT_ID.isNull())
			.and(DRIVER_PROFILES.VERIFICATION_STATUS.ne(DriverStatus.DEACTIVATED.name()))
			.orderBy(VERIFICATION_DOCUMENTS.ID)
			.fetch(VERIFICATION_DOCUMENTS.ID);
	}

	/** Takes the place of the driver's picture before. @param image {@code null} when none could be made */
	public void save(UUID driverId, UUID documentId, UUID photoId, byte[] image, Instant now) {
		db.insertInto(DRIVER_PHOTOS)
			.set(DRIVER_PHOTOS.DRIVER_ID, driverId)
			.set(DRIVER_PHOTOS.DOCUMENT_ID, documentId)
			.set(DRIVER_PHOTOS.PHOTO_ID, photoId)
			.set(DRIVER_PHOTOS.IMAGE, image)
			.set(DRIVER_PHOTOS.MADE_AT, now)
			.onConflict(DRIVER_PHOTOS.DRIVER_ID)
			.doUpdate()
			.set(DRIVER_PHOTOS.DOCUMENT_ID, documentId)
			.set(DRIVER_PHOTOS.PHOTO_ID, photoId)
			.set(DRIVER_PHOTOS.IMAGE, image)
			.set(DRIVER_PHOTOS.MADE_AT, now)
			.execute();
	}

	public void delete(UUID driverId) {
		db.deleteFrom(DRIVER_PHOTOS).where(DRIVER_PHOTOS.DRIVER_ID.eq(driverId)).execute();
	}

}
