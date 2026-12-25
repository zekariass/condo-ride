package com.condoride.api.identity.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A staff account of the admin console (database design §3, {@code identity.staff_users}). Staff are a separate
 * realm from riders and drivers. {@code totpSecretEnc} is the AES-GCM ciphertext of the TOTP secret.
 */
public record StaffUser(UUID id, String email, String fullName, String passwordHash, byte[] totpSecretEnc,
		Status status, Instant mfaEnrolledAt, Long totpLastStep, boolean mustChangePassword, Instant lastSignedInAt) {

	public enum Status {
		ACTIVE, DISABLED
	}

	public boolean mfaEnrolled() {
		return mfaEnrolledAt != null && totpSecretEnc != null;
	}

	public boolean active() {
		return status == Status.ACTIVE;
	}

	/** Leaves the password hash and the TOTP secret out, so the record is safe to log by accident. */
	@Override
	public String toString() {
		return "StaffUser[id=" + id + ", status=" + status + ", mfaEnrolled=" + mfaEnrolled() + "]";
	}

}
