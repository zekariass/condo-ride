package com.condoride.api.identity.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.admin.application.AppConfigProperties;
import com.condoride.api.identity.domain.PhoneNumbers;
import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.domain.User.Status;
import com.condoride.api.identity.infrastructure.ClosureStore;
import com.condoride.api.identity.infrastructure.ConsentStore;
import com.condoride.api.identity.infrastructure.DeviceStore;
import com.condoride.api.identity.infrastructure.OtpChallengeStore;
import com.condoride.api.identity.infrastructure.RefreshTokenStore;
import com.condoride.api.identity.infrastructure.UserStore;
import com.condoride.api.notification.application.SmsSender;
import com.condoride.api.platform.id.Ids;
import com.condoride.api.platform.logging.Redact;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.ratelimit.RateLimiter;
import com.condoride.api.platform.security.AccessTokens;
import com.condoride.api.platform.security.AccessTokens.IssuedToken;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;
import com.condoride.jooq.identity.tables.records.OtpChallengesRecord;
import com.condoride.jooq.identity.tables.records.RefreshTokensRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Phone sign-in for riders and drivers (technical design §20.1, API specification §2.1): one-time codes by SMS,
 * then a 15-minute access token and a rotating 30-day refresh token bound to the device.
 * <p>
 * Rate-limit keys never hold a phone number, device id or address in clear ({@link RateLimitKeys}).
 */
@Service
public class PhoneSignIn {

	private static final Logger log = LoggerFactory.getLogger(PhoneSignIn.class);

	private static final String PURPOSE_LOGIN = "LOGIN";

	private final IdentityProperties properties;

	private final OtpChallengeStore challenges;

	private final UserStore users;

	private final ClosureStore closures;

	private final RefreshTokenStore refreshTokens;

	private final DeviceStore devices;

	private final ConsentStore consents;

	private final SmsSender sms;

	private final RateLimiter rateLimiter;

	private final RateLimitKeys keys;

	private final AppConfigProperties appConfig;

	private final AccessTokens accessTokens;

	private final TransactionTemplate tx;

	private final Clock clock;

	private final Tally tally;

	PhoneSignIn(IdentityProperties properties, OtpChallengeStore challenges, UserStore users,
			ClosureStore closures, RefreshTokenStore refreshTokens, DeviceStore devices, ConsentStore consents, SmsSender sms,
			RateLimiter rateLimiter, RateLimitKeys keys, AppConfigProperties appConfig, AccessTokens accessTokens,
			TransactionTemplate tx, Clock clock, Tally tally) {
		this.properties = properties;
		this.challenges = challenges;
		this.users = users;
		this.closures = closures;
		this.refreshTokens = refreshTokens;
		this.devices = devices;
		this.consents = consents;
		this.sms = sms;
		this.rateLimiter = rateLimiter;
		this.keys = keys;
		this.appConfig = appConfig;
		this.accessTokens = accessTokens;
		this.tx = tx;
		this.clock = clock;
		this.tally = tally;
		tally.startAtZero(SmsSender.TALLY, "kind", "code", "outcome", "accepted");
		tally.startAtZero(SmsSender.TALLY, "kind", "code", "outcome", "failed");
	}

	/** {@code POST /v1/auth/otp}. */
	public CodeSent requestCode(String phoneInput, String deviceId, String language, String ip) {
		String phone = PhoneNumbers.normalise(phoneInput)
			.orElseThrow(() -> new ApiException(ErrorCode.VALIDATION_FAILED, "problem.phone.invalid", new Object[0],
					Map.of("errors", List.of(Map.of("field", "phone", "message", "invalid")))));
		var otp = properties.otp();
		var limits = properties.rateLimits();
		String resendKey = "otp:resend:" + keys.phone(phone);
		rateLimiter.hitOrRefuse(resendKey, new RateLimiter.Limit(1, otp.resendAfter()));
		rateLimiter.hitOrRefuse("otp:phone:" + keys.phone(phone), limits.otpPerPhone());
		rateLimiter.hitOrRefuse("otp:device:" + keys.device(deviceId), limits.otpPerDevice());
		rateLimiter.hitOrRefuse("otp:ip:" + keys.ip(ip), limits.otpPerIp());
		// Last, so that callers stopped by their own limits do not use up the platform-wide budget.
		rateLimiter.hitOrRefuse("sms:global", limits.smsGlobal());

		Instant now = clock.instant();
		UUID challengeId = Ids.newId();
		String code = Secrets.numericCode(otp.length());
		Instant expiresAt = now.plus(otp.ttl());
		// Store and send the new code first; older open codes are invalidated only once it went out, so a failed send
		// leaves the code the user already has working. Nothing is held open across the SMS call.
		tx.executeWithoutResult(status -> challenges.insert(challengeId, phone, PURPOSE_LOGIN,
				codeHash(challengeId, code), expiresAt, deviceId, ip, now));
		try {
			sms.sendOtp(phone, code, otp.ttl(), language);
			tally.count(SmsSender.TALLY, "kind", "code", "outcome", "accepted");
		}
		catch (RuntimeException ex) {
			tally.count(SmsSender.TALLY, "kind", "code", "outcome", "failed");
			tx.executeWithoutResult(status -> challenges.consume(challengeId, now));
			// No SMS went out, so the user may try again at once.
			rateLimiter.reset(resendKey);
			throw ex;
		}
		tx.executeWithoutResult(status -> challenges.consumeOpenExcept(phone, challengeId, now));
		log.info("Sign-in code sent to {}", Redact.phone(phone));
		return new CodeSent(challengeId, expiresAt, now.plus(otp.resendAfter()), otp.length());
	}

	/** {@code POST /v1/auth/otp/verify}: creates the account on first sign-in, and brings back one that was to be deleted. */
	public SignedIn verify(Verification request, String ip) {
		rateLimiter.hitOrRefuse("otp:verify:ip:" + keys.ip(ip), properties.rateLimits().verifyPerIp());
		requireCurrentPolicies(request);
		Instant now = clock.instant();
		// The transaction commits wrong guesses before the error is raised, so they cannot be retried for free.
		VerifyOutcome outcome = tx.execute(status -> verifyInTransaction(request, now));
		return switch (outcome) {
			case VerifyOutcome.Success success -> success.signedIn();
			case VerifyOutcome.WrongCode wrong -> throw new ApiException(ErrorCode.OTP_INVALID, null, new Object[0],
					Map.of("attemptsRemaining", wrong.attemptsRemaining()));
			case VerifyOutcome.Failed failed -> throw new ApiException(failed.code());
		};
	}

	/**
	 * The consents recorded at sign-in must be for the documents in force ({@code GET /v1/app-config} policies).
	 * Checked before the code, so an outdated app does not use up an attempt.
	 */
	private void requireCurrentPolicies(Verification request) {
		FieldErrors errors = new FieldErrors();
		if (!appConfig.termsVersion().equals(request.termsVersion())) {
			errors.add("termsVersion", "must be the current terms version " + appConfig.termsVersion());
		}
		if (!appConfig.privacyVersion().equals(request.privacyVersion())) {
			errors.add("privacyVersion", "must be the current privacy version " + appConfig.privacyVersion());
		}
		errors.throwIfAny();
	}

	private VerifyOutcome verifyInTransaction(Verification request, Instant now) {
		OtpChallengesRecord challenge = challenges.lock(request.challengeId()).orElse(null);
		if (challenge == null || challenge.getConsumedAt() != null || !request.deviceId().equals(challenge.getDeviceId())) {
			return new VerifyOutcome.Failed(ErrorCode.OTP_EXPIRED);
		}
		if (!now.isBefore(challenge.getExpiresAt())) {
			challenges.consume(challenge.getId(), now);
			return new VerifyOutcome.Failed(ErrorCode.OTP_EXPIRED);
		}
		int maxAttempts = properties.otp().maxAttempts();
		if (!Secrets.sameDigest(codeHash(challenge.getId(), request.code()), challenge.getCodeHash())) {
			int attempts = challenges.recordWrongGuess(challenge.getId(), maxAttempts, now);
			return attempts >= maxAttempts ? new VerifyOutcome.Failed(ErrorCode.OTP_ATTEMPTS_EXCEEDED)
					: new VerifyOutcome.WrongCode(maxAttempts - attempts);
		}
		challenges.consume(challenge.getId(), now);

		String phone = challenge.getPhoneE164();
		User existing = users.lockByPhone(phone).orElse(null);
		boolean newUser = existing == null;
		boolean restored = !newUser && existing.status() == Status.CLOSED && restore(existing.id(), now);
		User user = newUser ? users.createPassenger(Ids.newId(), phone, request.languageOrDefault())
				: restored ? users.findById(existing.id()).orElseThrow() : existing;
		if (!user.status().maySignIn()) {
			return new VerifyOutcome.Failed(ErrorCode.ACCOUNT_DISABLED);
		}
		if (!newUser) {
			users.markPhoneVerified(user.id());
		}
		consents.grant(user.id(), "TERMS", request.termsVersion(), now);
		consents.grant(user.id(), "PRIVACY", request.privacyVersion(), now);
		// Tokens before the device, as everywhere, so that a refresh at the same moment cannot deadlock.
		refreshTokens.revokeForDevice(user.id(), request.deviceId(), now);
		devices.upsert(user.id(), request.deviceId(), request.platform(), null, request.appVersion(), now);
		Tokens tokens = issueTokens(user, Ids.newId(), Ids.newId(), request.deviceId(), now);
		log.info("User {} signed in{}", user.id(), newUser ? " (new account)" : restored ? " (the account stays)" : "");
		return new VerifyOutcome.Success(new SignedIn(tokens, user, newUser, restored));
	}

	/** Also when its time is over and the daily job has not come yet. */
	private boolean restore(UUID userId, Instant now) {
		return closures.open(userId).map(closure -> {
			closures.cancel(closure.getId(), now);
			users.setStatus(userId, Status.valueOf(closure.getStatusBefore()));
			return true;
		}).orElse(false);
	}

	/**
	 * {@code POST /v1/auth/token/refresh}: rotates the refresh token. Presenting a rotated (or revoked) token again
	 * ends the whole family, except for a retry: the same device, within {@code refreshRetryGrace} of the rotation,
	 * while the token it was exchanged for is still unused. The retry gets a new token and the unused one is revoked,
	 * so the family keeps exactly one live token.
	 */
	public Tokens refresh(String refreshToken, String deviceId, String ip) {
		rateLimiter.hit("refresh:ip:" + keys.ip(ip), properties.rateLimits().refreshPerIp());
		Instant now = clock.instant();
		RefreshOutcome outcome = tx.execute(status -> refreshInTransaction(refreshToken, deviceId, now));
		if (outcome.error() != null) {
			throw new ApiException(outcome.error());
		}
		return outcome.tokens();
	}

	private RefreshOutcome refreshInTransaction(String refreshToken, String deviceId, Instant now) {
		RefreshTokensRecord row = refreshTokens.lockByHash(Secrets.sha256(refreshToken)).orElse(null);
		if (row == null) {
			return RefreshOutcome.UNAUTHENTICATED;
		}
		if (row.getRevokedAt() != null) {
			// Usually the family is already over (logout, new sign-in). A successor revoked by a retry is presented
			// only if the retry did not come from its holder: end the family.
			endFamily(row, now, "Revoked refresh token presented");
			return RefreshOutcome.UNAUTHENTICATED;
		}
		if (!row.getDeviceId().equals(deviceId)) {
			endFamily(row, now, "Refresh token presented from another device");
			return RefreshOutcome.UNAUTHENTICATED;
		}
		RefreshTokensRecord unusedSuccessor = null;
		if (row.getRotatedAt() != null) {
			unusedSuccessor = retryableSuccessor(row, now);
			if (unusedSuccessor == null) {
				endFamily(row, now, "Refresh token reuse");
				return RefreshOutcome.UNAUTHENTICATED;
			}
		}
		if (!now.isBefore(row.getExpiresAt())) {
			return RefreshOutcome.UNAUTHENTICATED;
		}
		User user = users.findById(row.getUserId()).orElse(null);
		if (user == null || !user.status().maySignIn()) {
			refreshTokens.revokeFamily(row.getFamilyId(), now);
			return user == null ? RefreshOutcome.UNAUTHENTICATED : new RefreshOutcome(null, ErrorCode.ACCOUNT_DISABLED);
		}
		devices.seen(user.id(), deviceId, now);
		UUID nextId = Ids.newId();
		Tokens tokens = issueTokens(user, nextId, row.getFamilyId(), deviceId, now);
		if (unusedSuccessor == null) {
			refreshTokens.markRotated(row.getId(), nextId, now);
		}
		else {
			refreshTokens.revoke(unusedSuccessor.getId(), now);
			refreshTokens.repoint(row.getId(), nextId);
			log.info("Refresh retried within the grace window for user {}: replaced the unused token", row.getUserId());
		}
		return new RefreshOutcome(tokens, null);
	}

	/** The token {@code row} was exchanged for, locked, if a retry may replace it; otherwise {@code null}. */
	private RefreshTokensRecord retryableSuccessor(RefreshTokensRecord row, Instant now) {
		if (row.getReplacedBy() == null || !now.isBefore(row.getRotatedAt().plus(properties.refreshRetryGrace()))) {
			return null;
		}
		RefreshTokensRecord successor = refreshTokens.lock(row.getReplacedBy()).orElse(null);
		boolean unused = successor != null && successor.getRotatedAt() == null && successor.getRevokedAt() == null;
		return unused ? successor : null;
	}

	private void endFamily(RefreshTokensRecord row, Instant now, String reason) {
		int revoked = signOut(row, now);
		if (revoked > 0) {
			log.warn("{} for user {}: revoked {} token(s) of the family", reason, row.getUserId(), revoked);
		}
	}

	/**
	 * {@code POST /v1/auth/logout}: ends the session of this refresh token and removes the device's push token. Unknown
	 * tokens are ignored.
	 */
	public void logout(String refreshToken) {
		Instant now = clock.instant();
		tx.executeWithoutResult(status -> refreshTokens.lockByHash(Secrets.sha256(refreshToken))
			.ifPresent(row -> signOut(row, now)));
	}

	/** Messages to the device end with its session. A family that was over already says nothing about the current one. */
	private int signOut(RefreshTokensRecord row, Instant now) {
		int revoked = refreshTokens.revokeFamily(row.getFamilyId(), now);
		if (revoked > 0) {
			devices.removeToken(row.getUserId(), row.getDeviceId());
		}
		return revoked;
	}

	private Tokens issueTokens(User user, UUID refreshTokenId, UUID familyId, String deviceId, Instant now) {
		String refreshToken = Secrets.opaqueToken();
		Instant refreshExpiresAt = now.plus(properties.refreshTokenTtl());
		refreshTokens.insert(refreshTokenId, user.id(), familyId, Secrets.sha256(refreshToken), deviceId, refreshExpiresAt,
				now);
		IssuedToken access = accessTokens.issueForUser(user.id(), user.roles().stream().map(Enum::name).toList());
		return new Tokens(access.value(), access.expiresAt(), refreshToken, refreshExpiresAt);
	}

	private String codeHash(UUID challengeId, String code) {
		return Secrets.hmacSha256(properties.otp().pepper(), challengeId + ":" + code);
	}

	public record CodeSent(UUID challengeId, Instant expiresAt, Instant resendAvailableAt, int codeLength) {
	}

	/**
	 * @param platform {@code ANDROID}, {@code IOS} or {@code WEB}
	 * @param language preferred language for a new account; {@code am} when absent
	 * @param termsVersion and {@code privacyVersion}: the versions shown on the sign-in screen
	 */
	public record Verification(UUID challengeId, String code, String deviceId, String platform, String appVersion,
			String language, String termsVersion, String privacyVersion) {

		String languageOrDefault() {
			return language == null ? "am" : language;
		}

	}

	public record Tokens(String accessToken, Instant accessTokenExpiresAt, String refreshToken,
			Instant refreshTokenExpiresAt) {
	}

	/** @param restored the account was to be deleted, and stays because of this sign-in */
	public record SignedIn(Tokens tokens, User user, boolean newUser, boolean restored) {
	}

	/** New tokens, or the error to raise once the transaction has committed (revocations must stick). */
	private record RefreshOutcome(Tokens tokens, ErrorCode error) {

		static final RefreshOutcome UNAUTHENTICATED = new RefreshOutcome(null, ErrorCode.UNAUTHENTICATED);

	}

	private sealed interface VerifyOutcome {

		record Success(SignedIn signedIn) implements VerifyOutcome {
		}

		record WrongCode(int attemptsRemaining) implements VerifyOutcome {
		}

		record Failed(ErrorCode code) implements VerifyOutcome {
		}

	}

}
