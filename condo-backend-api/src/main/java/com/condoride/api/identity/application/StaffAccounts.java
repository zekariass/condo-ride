package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.identity.infrastructure.StaffUserStore;
import com.condoride.api.platform.id.Ids;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Creates staff accounts. New accounts have no MFA: the first sign-in goes through enrolment. Administrators create
 * accounts through {@link StaffManagement}; the bootstrap admin comes from configuration ({@link StaffBootstrap}).
 */
@Service
public class StaffAccounts {

	private final StaffUserStore staff;

	private final StaffPasswords passwords;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	private final Clock clock;

	StaffAccounts(StaffUserStore staff, StaffPasswords passwords, AuditTrail audit, TransactionTemplate tx,
			Clock clock) {
		this.staff = staff;
		this.passwords = passwords;
		this.audit = audit;
		this.tx = tx;
		this.clock = clock;
	}

	/**
	 * @param createdBy the staff member creating the account, or {@code null} for the system
	 * @throws IllegalArgumentException when the password is shorter than {@value StaffProperties#MIN_PASSWORD_LENGTH}
	 * characters
	 */
	public UUID create(String email, String fullName, String password, List<StaffRoleAssignment> roles,
			UUID createdBy) {
		String hash = passwords.hash(password);
		UUID id = Ids.newId();
		tx.executeWithoutResult(status -> createInTransaction(id, email, fullName, hash, roles, createdBy));
		return id;
	}

	void createInTransaction(UUID id, String email, String fullName, String passwordHash,
			List<StaffRoleAssignment> roles, UUID createdBy) {
		Instant now = clock.instant();
		staff.insert(id, email.strip(), fullName.strip(), passwordHash, now);
		roles.forEach(role -> staff.grantRole(id, role.role().name(), role.scopeType().name(), role.scopeId()));
		AuditEntry entry = createdBy == null ? AuditEntry.system("STAFF_USER_CREATED", "STAFF_USER", id.toString())
				: AuditEntry.staff(createdBy, "STAFF_USER_CREATED", "STAFF_USER", id.toString());
		audit.record(entry.after(Map.of("roles", roles)));
	}

	/** For {@link StaffBootstrap}: the hash is computed outside the bootstrap transaction. */
	String hashPassword(String password) {
		return passwords.hash(password);
	}

}
