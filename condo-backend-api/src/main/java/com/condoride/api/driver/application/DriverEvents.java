package com.condoride.api.driver.application;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.condoride.api.driver.domain.DocumentStatus;
import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.driver.domain.DriverStatus;

/**
 * Events of the driver module, published in the transaction of the change (outbox, technical design §11.1). They
 * carry ids and codes only: no names, document numbers or officers' notes.
 */
public final class DriverEvents {

	private DriverEvents() {
	}

	/** @param from {@code null} when the driver has just applied */
	public record DriverStatusChanged(UUID eventId, UUID driverId, DriverStatus from, DriverStatus to, Instant at) {

		/** The driver may not drive any more: SUSPENDED or DEACTIVATED. */
		public boolean endsDriving() {
			return to == DriverStatus.SUSPENDED || to == DriverStatus.DEACTIVATED;
		}

		/** {@link #to()} as text, for modules that do not know {@link DriverStatus}. */
		public String newStatus() {
			return to.name();
		}

	}

	/** @param status APPROVED or REJECTED */
	public record DocumentReviewed(UUID eventId, UUID documentId, UUID driverId, UUID vehicleId, DocumentType type,
			DocumentStatus status, Instant at) {
	}

	public record DocumentExpired(UUID eventId, UUID documentId, UUID driverId, UUID vehicleId, DocumentType type,
			LocalDate expiresOn, Instant at) {
	}

	/** @param reminderDays 30, 14 or 3; once each per document, although {@code daysLeft} can be lower */
	public record DocumentExpiring(UUID eventId, UUID documentId, UUID driverId, UUID vehicleId, DocumentType type,
			LocalDate expiresOn, int daysLeft, int reminderDays, Instant at) {
	}

}
