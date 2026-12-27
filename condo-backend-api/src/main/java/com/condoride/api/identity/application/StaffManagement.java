package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.identity.application.StaffRole.ScopeType;
import com.condoride.api.identity.domain.StaffUser;
import com.condoride.api.identity.infrastructure.StaffMfaChallengeStore;
import com.condoride.api.identity.infrastructure.StaffUserStore;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.jooq.identity.tables.records.StaffRoleAssignmentsRecord;
import io.swagger.v3.oas.annotations.media.Schema;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Staff accounts and roles, managed by global {@code PLATFORM_ADMIN}s (technical design §20.1).
 *
 * <p>Every change takes one advisory lock, then checks the caller's role again and locks the account. So when two
 * administrators act on each other at once, the second one is no longer an administrator when its turn comes, and one
 * active {@code PLATFORM_ADMIN} always remains. A change of role, password or MFA ends the person's sessions and any
 * half-finished sign-in in the same transaction.
 *
 * <p>Temporary passwords are returned once, stored only as a hash, and never logged or audited.
 */
@Service
public class StaffManagement {

	private static final String STAFF_USER = "STAFF_USER";

	private final StaffUserStore staff;

	private final StaffMfaChallengeStore challenges;

	private final StaffAccounts accounts;

	private final StaffAccess access;

	private final StaffPasswords passwords;

	private final StaffProperties properties;

	private final RateLimiter rateLimiter;

	private final AuditTrail audit;

	private final TransactionTemplate tx;

	private final Clock clock;

	StaffManagement(StaffUserStore staff, StaffMfaChallengeStore challenges, StaffAccounts accounts, StaffAccess access,
			StaffPasswords passwords, StaffProperties properties, RateLimiter rateLimiter, AuditTrail audit,
			TransactionTemplate tx, Clock clock) {
		this.staff = staff;
		this.challenges = challenges;
		this.accounts = accounts;
		this.access = access;
		this.passwords = passwords;
		this.properties = properties;
		this.rateLimiter = rateLimiter;
		this.audit = audit;
		this.tx = tx;
		this.clock = clock;
	}

	// ---------------------------------------------------------------------------------------------- reads

	/** Every account, by name. */
	public List<StaffMember> list(UUID adminId) {
		requireAdmin(adminId);
		Map<UUID, List<StaffRoleAssignment>> roles = staff.allRoles()
			.entrySet()
			.stream()
			.collect(Collectors.toMap(Map.Entry::getKey,
					entry -> entry.getValue().stream().map(StaffManagement::assignment).toList()));
		return staff.findAll()
			.stream()
			.map(user -> StaffMember.of(user, roles.getOrDefault(user.id(), List.of())))
			.toList();
	}

	public StaffMember get(UUID adminId, UUID staffId) {
		requireAdmin(adminId);
		return member(staffId);
	}

	// ---------------------------------------------------------------------------------------------- changes

	/** A new account with a temporary password; the first sign-in enrols MFA and then asks for a new password. */
	public CreatedStaff create(UUID adminId, String email, String fullName, List<RoleInput> roles) {
		List<StaffRoleAssignment> assignments = assignments(roles, "roles");
		String password = Secrets.temporaryPassword();
		String hash = passwords.hash(password);
		UUID id = Ids.newId();
		try {
			StaffMember created = tx.execute(status -> {
				staff.lockForManagement();
				requireAdmin(adminId);
				accounts.createInTransaction(id, email, fullName, hash, assignments, adminId);
				staff.setPassword(id, hash, true, clock.instant());
				return member(id);
			});
			return new CreatedStaff(created, password);
		}
		catch (DuplicateKeyException ex) {
			throw new ApiException(ErrorCode.INVALID_STATE, "problem.staff.emailTaken", new Object[0],
					Map.of("errors", List.of(Map.of("field", "email", "message", "already in use"))));
		}
	}

	/** Replaces all roles. Unchanged roles leave the sessions alone. */
	public StaffMember replaceRoles(UUID adminId, UUID staffId, List<RoleInput> roles) {
		List<StaffRoleAssignment> wanted = assignments(roles, "");
		return change(adminId, staffId, false, now -> {
			List<StaffRoleAssignment> before = access.roles(staffId);
			if (Set.copyOf(before).equals(Set.copyOf(wanted))) {
				return;
			}
			staff.deleteRoles(staffId);
			wanted.forEach(
					role -> staff.grantRole(staffId, role.role().name(), role.scopeType().name(), role.scopeId()));
			endSignIns(staffId, now);
			audit.record(entry(adminId, "STAFF_ROLES_CHANGED", staffId).before(Map.of("roles", before))
				.after(Map.of("roles", access.roles(staffId))));
		});
	}

	public StaffMember disable(UUID adminId, UUID staffId) {
		return setStatus(adminId, staffId, StaffUser.Status.DISABLED, "STAFF_USER_DISABLED");
	}

	public StaffMember enable(UUID adminId, UUID staffId) {
		return setStatus(adminId, staffId, StaffUser.Status.ACTIVE, "STAFF_USER_ENABLED");
	}

	/** Signs the person out everywhere; the only change administrators may make to their own account. */
	public StaffMember revokeSessions(UUID adminId, UUID staffId) {
		return change(adminId, staffId, true, now -> {
			int revoked = endSignIns(staffId, now);
			audit.record(entry(adminId, "STAFF_SESSIONS_REVOKED", staffId).after(Map.of("sessions", revoked)));
		});
	}

	/** For a lost authenticator: the next sign-in enrols a new one. */
	public StaffMember resetMfa(UUID adminId, UUID staffId) {
		return change(adminId, staffId, false, now -> {
			staff.clearMfa(staffId, now);
			endSignIns(staffId, now);
			audit.record(entry(adminId, "STAFF_MFA_RESET", staffId));
		});
	}

	/** @return the temporary password, shown once */
	public String resetPassword(UUID adminId, UUID staffId) {
		String password = Secrets.temporaryPassword();
		String hash = passwords.hash(password);
		change(adminId, staffId, false, now -> {
			staff.setPassword(staffId, hash, true, now);
			endSignIns(staffId, now);
			audit.record(entry(adminId, "STAFF_PASSWORD_RESET", staffId));
		});
		return password;
	}

	/**
	 * {@code POST /admin/v1/me/password}. Attempts are counted per person, because each one tests the current
	 * password. Ends the person's other sessions.
	 */
	public void changeOwnPassword(UUID staffId, UUID sessionId, String currentPassword, String newPassword) {
		rateLimiter.hitOrRefuse("staff:password:" + staffId, properties.rateLimits().passwordChange());
		StaffUser user = staff.findById(staffId).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
		if (!passwords.matches(currentPassword, user.passwordHash())) {
			tx.executeWithoutResult(status -> audit
				.record(AuditEntry.staff(staffId, "STAFF_PASSWORD_CHANGE_FAILED", STAFF_USER, staffId.toString())
					.reason("WRONG_PASSWORD")));
			throw wrongCurrentPassword();
		}
		if (newPassword.equals(currentPassword)) {
			throw FieldErrors.of("newPassword", "must differ from the current password");
		}
		String hash = passwords.hash(newPassword);
		tx.executeWithoutResult(status -> {
			StaffUser locked = staff.lock(staffId).orElseThrow();
			Instant now = clock.instant();
			// An administrator may have disabled the account or reset the password since the check above.
			if (!staff.hasActiveSession(staffId, sessionId, now)) {
				throw new ApiException(ErrorCode.UNAUTHENTICATED);
			}
			if (!locked.passwordHash().equals(user.passwordHash())) {
				throw wrongCurrentPassword();
			}
			staff.setPassword(staffId, hash, false, now);
			staff.revokeSessions(staffId, sessionId, now);
			challenges.consumeAll(staffId, now);
			audit.record(AuditEntry.staff(staffId, "STAFF_PASSWORD_CHANGED", STAFF_USER, staffId.toString()));
		});
	}

	// ---------------------------------------------------------------------------------------------- rules

	private StaffMember setStatus(UUID adminId, UUID staffId, StaffUser.Status status, String action) {
		return change(adminId, staffId, false, now -> {
			StaffUser.Status before = staff.findById(staffId).orElseThrow().status();
			if (before == status) {
				return;
			}
			staff.updateStatus(staffId, status, now);
			endSignIns(staffId, now);
			audit.record(entry(adminId, action, staffId).before(Map.of("status", before))
				.after(Map.of("status", status)));
		});
	}

	/** Runs one administrator's change of one account under the locks and checks described on the class. */
	private StaffMember change(UUID adminId, UUID staffId, boolean selfAllowed, Change change) {
		return tx.execute(status -> {
			staff.lockForManagement();
			requireAdmin(adminId);
			staff.lock(staffId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
			if (!selfAllowed && adminId.equals(staffId)) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.staff.notSelf");
			}
			change.apply(clock.instant());
			// Follows from the checks above; stated as the invariant it is, in case one of them is ever relaxed.
			if (!staff.anyActiveWithGlobalRole(StaffRole.PLATFORM_ADMIN.name())) {
				throw new ApiException(ErrorCode.INVALID_STATE, "problem.staff.lastAdmin");
			}
			return member(staffId);
		});
	}

	/** The current assignment, not the token's claim: it must be global and the account active. */
	private void requireAdmin(UUID adminId) {
		boolean active = staff.findById(adminId).filter(StaffUser::active).isPresent();
		if (!active || !access.hasGlobalRole(adminId, StaffRole.PLATFORM_ADMIN)) {
			throw new ApiException(ErrorCode.FORBIDDEN);
		}
	}

	private int endSignIns(UUID staffId, Instant now) {
		challenges.consumeAll(staffId, now);
		return staff.revokeSessions(staffId, null, now);
	}

	/** @param field the name of the list in the request, empty when the body is the list itself */
	private static List<StaffRoleAssignment> assignments(List<RoleInput> roles, String field) {
		FieldErrors errors = new FieldErrors();
		List<StaffRoleAssignment> assignments = new ArrayList<>();
		for (int i = 0; i < roles.size(); i++) {
			RoleInput input = roles.get(i);
			String item = field + "[" + i + "]";
			if ((input.scopeType() == ScopeType.GLOBAL) != (input.scopeId() == null)) {
				errors.add(item + ".scopeId", "required for COMMUNITY scope, and only there");
				continue;
			}
			if (input.role() == StaffRole.PLATFORM_ADMIN && input.scopeType() != ScopeType.GLOBAL) {
				errors.add(item + ".scopeType", "PLATFORM_ADMIN is always GLOBAL");
				continue;
			}
			StaffRoleAssignment assignment = new StaffRoleAssignment(input.role(), input.scopeType(), input.scopeId());
			if (assignments.contains(assignment)) {
				errors.add(item, "repeated role");
				continue;
			}
			assignments.add(assignment);
		}
		errors.throwIfAny();
		return List.copyOf(assignments);
	}

	private static ApiException wrongCurrentPassword() {
		return FieldErrors.of("currentPassword", "is not right");
	}

	private static AuditEntry entry(UUID adminId, String action, UUID staffId) {
		return AuditEntry.staff(adminId, action, STAFF_USER, staffId.toString()).role(StaffRole.PLATFORM_ADMIN.name());
	}

	private StaffMember member(UUID staffId) {
		StaffUser user = staff.findById(staffId).orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND));
		return StaffMember.of(user, access.roles(staffId));
	}

	private static StaffRoleAssignment assignment(StaffRoleAssignmentsRecord row) {
		return new StaffRoleAssignment(StaffRole.valueOf(row.getRole()), ScopeType.valueOf(row.getScopeType()),
				row.getScopeId());
	}

	@FunctionalInterface
	private interface Change {

		void apply(Instant now);

	}

	/** One requested role; {@code scopeId} is the community for COMMUNITY scope. */
	public record RoleInput(StaffRole role, ScopeType scopeType, UUID scopeId) {
	}

	@Schema(name = "StaffMember")
	public record StaffMember(UUID id, String email, String fullName, StaffStatus status, boolean mfaEnrolled,
			@Schema(types = { "string", "null" }) Instant lastSignedInAt, List<StaffRoleAssignment> roles) {

		static StaffMember of(StaffUser user, List<StaffRoleAssignment> roles) {
			return new StaffMember(user.id(), user.email(), user.fullName(), StaffStatus.valueOf(user.status().name()),
					user.mfaEnrolled(), user.lastSignedInAt(), roles);
		}

	}

	@Schema(name = "StaffStatus")
	public enum StaffStatus {

		ACTIVE, DISABLED

	}

	@Schema(name = "CreatedStaff")
	public record CreatedStaff(StaffMember staff, String temporaryPassword) {

		@Override
		public String toString() {
			return "CreatedStaff[staff=" + staff.id() + "]";
		}

	}

}
