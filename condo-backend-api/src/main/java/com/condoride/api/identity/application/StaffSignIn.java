package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;

import com.condoride.api.admin.application.AuditEntry;
import com.condoride.api.admin.application.AuditTrail;
import com.condoride.api.identity.domain.StaffUser;
import com.condoride.api.identity.infrastructure.StaffMfaChallengeStore;
import com.condoride.api.identity.infrastructure.StaffUserStore;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.logging.Redact;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.security.AccessTokens.IssuedToken;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.identity.tables.records.StaffMfaChallengesRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Staff sign-in for the admin console (technical design §20.1, API specification §2.9): email and password, then a
 * TOTP code from an authenticator app. A correct password yields only a short-lived, single-purpose
 * {@code mfaToken}; the access token comes after the code, bound to an 8-hour server-side session.
 * <p>
 * Every outcome is audited in {@code admin.audit_logs} except attempts on unknown emails, which are logged with the
 * email redacted. Wrong guesses are committed before the error is raised, so they cannot be retried for free.
 */
@Service
public class StaffSignIn {

	private static final Logger log = LoggerFactory.getLogger(StaffSignIn.class);

	private static final String STAFF_USER = "STAFF_USER";

	private final StaffProperties properties;

	private final StaffUserStore staff;

	private final StaffMfaChallengeStore challenges;

	private final StaffPasswords passwords;

	private final StaffAccess access;

	private final FieldCipher cipher;

	private final AuditTrail audit;

	private final RateLimiter rateLimiter;

	private final RateLimitKeys keys;

	private final AccessTokens accessTokens;

	private final TransactionTemplate tx;

	private final Clock clock;

	StaffSignIn(StaffProperties properties, StaffUserStore staff, StaffMfaChallengeStore challenges,
			StaffPasswords passwords, StaffAccess access, FieldCipher cipher, AuditTrail audit,
			RateLimiter rateLimiter, RateLimitKeys keys, AccessTokens accessTokens, TransactionTemplate tx,
			Clock clock) {
		this.properties = properties;
		this.staff = staff;
		this.challenges = challenges;
		this.passwords = passwords;
		this.access = access;
		this.cipher = cipher;
		this.audit = audit;
		this.rateLimiter = rateLimiter;
		this.keys = keys;
		this.accessTokens = accessTokens;
		this.tx = tx;
		this.clock = clock;
	}

	/** {@code POST /admin/v1/auth/login}. */
	public MfaChallenge login(String email, String password, String ip) {
		var limits = properties.rateLimits();
		rateLimiter.hitOrRefuse("staff:login:email:" + keys.email(email), limits.loginPerEmail());
		rateLimiter.hitOrRefuse("staff:login:ip:" + keys.ip(ip), limits.loginPerIp());

		StaffUser user = staff.findByEmail(email.strip()).orElse(null);
		if (user == null) {
			passwords.matchesNothing(password);
			log.warn("Staff sign-in failed: no account for {}", Redact.email(email));
			throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
		}
		if (!passwords.matches(password, user.passwordHash())) {
			auditFailure(user.id(), "WRONG_PASSWORD");
			log.warn("Staff sign-in failed for {}: wrong password", user.id());
			throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
		}
		if (!user.active()) {
			auditFailure(user.id(), "ACCOUNT_DISABLED");
			throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
		}
		Instant now = clock.instant();
		String rehash = passwords.needsRehash(user.passwordHash()) ? passwords.hash(password) : null;
		String mfaToken = Secrets.opaqueToken();
		Instant expiresAt = now.plus(properties.mfaTokenTtl());
		tx.executeWithoutResult(status -> {
			// The password was checked without a lock: it may have been reset, or the account disabled, meanwhile.
			StaffUser locked = staff.lock(user.id()).orElseThrow();
			if (!locked.active() || !locked.passwordHash().equals(user.passwordHash())) {
				throw new ApiException(ErrorCode.INVALID_CREDENTIALS);
			}
			if (rehash != null) {
				staff.updatePasswordHash(user.id(), rehash, now);
			}
			challenges.insert(Ids.newId(), user.id(), Secrets.sha256(mfaToken), expiresAt, ip, now);
		});
		return new MfaChallenge(mfaToken, expiresAt, user.mfaEnrolled());
	}

	/** {@code POST /admin/v1/auth/mfa/enrol}: a new secret for an account without MFA. Calling it again replaces it. */
	public MfaEnrolment startEnrolment(String mfaToken, String ip) {
		rateLimiter.hitOrRefuse("staff:mfa:ip:" + keys.ip(ip), properties.rateLimits().mfaPerIp());
		Instant now = clock.instant();
		Outcome<MfaEnrolment> outcome = tx.execute(status -> withChallenge(mfaToken, now, (challenge, user) -> {
			if (user.mfaEnrolled()) {
				return Outcome.failed(ErrorCode.INVALID_STATE, "problem.mfa.alreadyEnrolled");
			}
			byte[] secret = Totp.newSecret();
			challenges.setPendingSecret(challenge.getId(), cipher.encrypt(secret, pendingContext(challenge.getId())));
			String base32 = Totp.base32(secret);
			return Outcome.success(new MfaEnrolment(base32, Totp.otpauthUri(base32, user.email())));
		}));
		return outcome.orThrow();
	}

	/** {@code POST /admin/v1/auth/mfa/enrol/confirm}: the first code proves the app holds the secret. */
	public SignedIn confirmEnrolment(String mfaToken, String code, String ip, String userAgent) {
		rateLimiter.hitOrRefuse("staff:mfa:ip:" + keys.ip(ip), properties.rateLimits().mfaPerIp());
		Instant now = clock.instant();
		Outcome<SignedIn> outcome = tx.execute(status -> withChallenge(mfaToken, now, (challenge, user) -> {
			if (user.mfaEnrolled()) {
				return Outcome.failed(ErrorCode.INVALID_STATE, "problem.mfa.alreadyEnrolled");
			}
			if (challenge.getPendingTotpSecretEnc() == null) {
				return Outcome.failed(ErrorCode.INVALID_STATE, "problem.mfa.enrolFirst");
			}
			byte[] secret = cipher.decrypt(challenge.getPendingTotpSecretEnc(), pendingContext(challenge.getId()));
			OptionalLong step = Totp.match(secret, code, now, null);
			if (step.isEmpty()) {
				return wrongCode(challenge, user, now);
			}
			staff.completeMfaEnrolment(user.id(), cipher.encrypt(secret, secretContext(user.id())), step.getAsLong(),
					now);
			audit.record(AuditEntry.staff(user.id(), "STAFF_MFA_ENROLLED", STAFF_USER, user.id().toString()));
			challenges.consume(challenge.getId(), now);
			return Outcome.success(openSession(user, ip, userAgent, now));
		}));
		return outcome.orThrow();
	}

	/** {@code POST /admin/v1/auth/mfa/verify}. */
	public SignedIn verify(String mfaToken, String code, String ip, String userAgent) {
		rateLimiter.hitOrRefuse("staff:mfa:ip:" + keys.ip(ip), properties.rateLimits().mfaPerIp());
		Instant now = clock.instant();
		Outcome<SignedIn> outcome = tx.execute(status -> withChallenge(mfaToken, now, (challenge, user) -> {
			if (!user.mfaEnrolled()) {
				return Outcome.failed(ErrorCode.MFA_REQUIRED, "problem.mfa.notEnrolled");
			}
			byte[] secret = cipher.decrypt(user.totpSecretEnc(), secretContext(user.id()));
			OptionalLong step = Totp.match(secret, code, now, user.totpLastStep());
			if (step.isEmpty()) {
				return wrongCode(challenge, user, now);
			}
			staff.recordTotpStep(user.id(), step.getAsLong());
			challenges.consume(challenge.getId(), now);
			return Outcome.success(openSession(user, ip, userAgent, now));
		}));
		return outcome.orThrow();
	}

	/** {@code POST /admin/v1/auth/logout}: ends the session of the presented token. */
	public void logout(UUID staffId, UUID sessionId) {
		Instant now = clock.instant();
		tx.executeWithoutResult(status -> {
			if (staff.revokeSession(sessionId, staffId, now)) {
				audit.record(AuditEntry.staff(staffId, "STAFF_SIGNED_OUT", "STAFF_SESSION", sessionId.toString()));
			}
		});
	}

	/** {@code GET /admin/v1/me}. */
	public StaffProfile profile(UUID staffId) {
		StaffUser user = staff.findById(staffId).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
		return new StaffProfile(user.id(), user.email(), user.fullName(), access.roles(user.id()),
				user.mustChangePassword());
	}

	/**
	 * Locks the challenge and its staff member and runs {@code step} if the challenge is still usable: unknown,
	 * used, expired or exhausted tokens are {@code UNAUTHENTICATED}; a disabled account is {@code ACCOUNT_DISABLED}.
	 */
	private <T> Outcome<T> withChallenge(String mfaToken, Instant now, ChallengeStep<T> step) {
		String tokenHash = Secrets.sha256(mfaToken);
		// Staff row first, then the challenge: the order staff management uses, so the two cannot deadlock.
		StaffUser user = challenges.findStaffId(tokenHash).flatMap(staff::lock).orElse(null);
		StaffMfaChallengesRecord challenge = user == null ? null : challenges.lockByHash(tokenHash).orElse(null);
		if (challenge == null || challenge.getConsumedAt() != null) {
			return Outcome.failed(ErrorCode.UNAUTHENTICATED, "problem.mfa.tokenExpired");
		}
		if (!now.isBefore(challenge.getExpiresAt())) {
			challenges.consume(challenge.getId(), now);
			return Outcome.failed(ErrorCode.UNAUTHENTICATED, "problem.mfa.tokenExpired");
		}
		if (!user.active()) {
			challenges.consume(challenge.getId(), now);
			auditFailure(user.id(), "ACCOUNT_DISABLED");
			return Outcome.failed(ErrorCode.ACCOUNT_DISABLED, null);
		}
		return step.apply(challenge, user);
	}

	private <T> Outcome<T> wrongCode(StaffMfaChallengesRecord challenge, StaffUser user, Instant now) {
		int max = properties.mfaMaxAttempts();
		int attempts = challenges.recordWrongCode(challenge.getId(), max, now);
		int remaining = Math.max(0, max - attempts);
		auditFailure(user.id(), remaining == 0 ? "MFA_ATTEMPTS_EXHAUSTED" : "WRONG_MFA_CODE");
		return new Outcome<>(null, ErrorCode.MFA_INVALID, null, Map.of("attemptsRemaining", remaining));
	}

	private SignedIn openSession(StaffUser user, String ip, String userAgent, Instant now) {
		List<StaffRoleAssignment> roles = access.roles(user.id());
		List<String> roleNames = roles.stream().map(role -> role.role().name()).distinct().sorted().toList();
		UUID sessionId = Ids.newId();
		IssuedToken token = accessTokens.issueForStaff(user.id(), sessionId, roleNames);
		staff.insertSession(sessionId, user.id(), token.expiresAt(), ip, truncate(userAgent), now);
		staff.markSignedIn(user.id(), now);
		audit.record(AuditEntry.staff(user.id(), "STAFF_SIGNED_IN", "STAFF_SESSION", sessionId.toString()));
		log.info("Staff {} signed in", user.id());
		return new SignedIn(token.value(), token.expiresAt(),
				new StaffProfile(user.id(), user.email(), user.fullName(), roles, user.mustChangePassword()));
	}

	/** A failed attempt on a known account. The actor is unknown (whoever tried), so the entry is SYSTEM's. */
	private void auditFailure(UUID staffId, String reason) {
		tx.executeWithoutResult(status -> audit
			.record(AuditEntry.system("STAFF_SIGN_IN_FAILED", STAFF_USER, staffId.toString()).reason(reason)));
	}

	private static String truncate(String userAgent) {
		return userAgent == null || userAgent.length() <= 256 ? userAgent : userAgent.substring(0, 256);
	}

	private static String secretContext(UUID staffId) {
		return "identity.staff_users.totp_secret_enc:" + staffId;
	}

	private static String pendingContext(UUID challengeId) {
		return "identity.staff_mfa_challenges.pending_totp_secret_enc:" + challengeId;
	}

	/** Returned by a correct password: present {@code mfaToken} to the MFA step within 5 minutes. */
	public record MfaChallenge(String mfaToken, Instant mfaTokenExpiresAt, boolean mfaEnrolled) {

		@Override
		public String toString() {
			return "MfaChallenge[mfaTokenExpiresAt=" + mfaTokenExpiresAt + ", mfaEnrolled=" + mfaEnrolled + "]";
		}

	}

	/** The base32 secret and the {@code otpauth://} URI to show as a QR code. */
	public record MfaEnrolment(String secret, String otpauthUri) {

		@Override
		public String toString() {
			return "MfaEnrolment[REDACTED]";
		}

	}

	/**
	 * @param mustChangePassword a temporary password is in use: until it is changed, {@code /admin/v1} answers 403 to
	 * everything but this profile, sign-out and the password change
	 */
	public record StaffProfile(UUID id, String email, String fullName, List<StaffRoleAssignment> roles,
			boolean mustChangePassword) {
	}

	public record SignedIn(String accessToken, Instant accessTokenExpiresAt, StaffProfile staff) {

		@Override
		public String toString() {
			return "SignedIn[staff=" + staff.id() + "]";
		}

	}

	@FunctionalInterface
	private interface ChallengeStep<T> {

		Outcome<T> apply(StaffMfaChallengesRecord challenge, StaffUser user);

	}

	/** The result of one transaction: a value, or an error raised after the commit. */
	private record Outcome<T>(T value, ErrorCode error, String detailKey, Map<String, Object> problemProperties) {

		static <T> Outcome<T> success(T value) {
			return new Outcome<>(value, null, null, Map.of());
		}

		static <T> Outcome<T> failed(ErrorCode error, String detailKey) {
			return new Outcome<>(null, error, detailKey, Map.of());
		}

		T orThrow() {
			if (error != null) {
				throw new ApiException(error, detailKey, new Object[0], problemProperties);
			}
			return value;
		}

	}

}
