package com.condoride.api.identity.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.stream.Stream;

import com.condoride.api.admin.application.AppConfigProperties;
import com.condoride.api.admin.application.AppConfigProperties.PolicyChange;
import com.condoride.api.identity.domain.User;
import com.condoride.api.identity.domain.User.CalendarDisplay;
import com.condoride.api.identity.domain.User.TimeDisplay;
import com.condoride.api.identity.infrastructure.ConsentStore;
import com.condoride.api.identity.infrastructure.DeviceStore;
import com.condoride.api.identity.infrastructure.UserStore;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.FieldErrors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The caller's own account: {@code /v1/me}, devices and consents (API specification §2.1). */
@Service
public class Profiles {

	private final UserStore users;

	private final DeviceStore devices;

	private final ConsentStore consents;

	private final AppConfigProperties appConfig;

	private final Clock clock;

	private final List<CapabilityProvider> capabilityProviders;

	Profiles(UserStore users, DeviceStore devices, ConsentStore consents, AppConfigProperties appConfig, Clock clock,
			List<CapabilityProvider> capabilityProviders) {
		this.users = users;
		this.devices = devices;
		this.consents = consents;
		this.appConfig = appConfig;
		this.clock = clock;
		this.capabilityProviders = capabilityProviders;
	}

	@Transactional(readOnly = true)
	public User get(UUID userId) {
		return users.findById(userId).orElseThrow(() -> new ApiException(ErrorCode.UNAUTHENTICATED));
	}

	/**
	 * Capabilities shape the app's UI; the server re-checks them on every call (API specification §1.3).
	 * They come from the modules that own the rules, through {@link CapabilityProvider}.
	 */
	public List<String> capabilities(User user) {
		return capabilityProviders.stream()
			.flatMap(provider -> provider.capabilitiesOf(user.id()).stream())
			.distinct()
			.sorted()
			.toList();
	}

	/**
	 * The terms and the privacy policy whose current version this person has not agreed to yet, so that the app tells
	 * them what changes. Nothing is refused until then: somebody may be on a trip, or need help.
	 */
	@Transactional(readOnly = true)
	public List<NewPolicy> newPolicies(UUID userId) {
		return Stream.of(new NewPolicy(PolicyDocument.TERMS, appConfig.termsVersion(), appConfig.termsChange()),
				new NewPolicy(PolicyDocument.PRIVACY, appConfig.privacyVersion(), appConfig.privacyChange()))
			.filter(policy -> !consents.agreed(userId, policy.document().name(), policy.version()))
			.toList();
	}

	/**
	 * {@code PATCH /v1/me}: null fields keep their value. With {@code versionMatches} (from {@code If-Match}) a
	 * version it does not accept, that is a concurrent change, is rejected with {@code 412 PRECONDITION_FAILED}.
	 *
	 * @param versionMatches {@code null}: no precondition
	 */
	@Transactional
	public User update(UUID userId, IntPredicate versionMatches, ProfileChange change) {
		User current = get(userId);
		if (versionMatches != null && !versionMatches.test(current.version())) {
			throw new ApiException(ErrorCode.PRECONDITION_FAILED);
		}
		return users
			.updateProfile(userId, current.version(), pick(change.firstName(), current.firstName()),
					pick(change.lastName(), current.lastName()), pick(change.language(), current.preferredLanguage()),
					pick(change.timeDisplay(), current.timeDisplay()),
					pick(change.calendarDisplay(), current.calendarDisplay()))
			.orElseThrow(() -> new ApiException(ErrorCode.PRECONDITION_FAILED));
	}

	/**
	 * {@code PUT /v1/me/devices/{deviceId}}.
	 *
	 * @param pushToken {@code null} keeps the stored one, empty removes it
	 */
	@Transactional
	public void registerDevice(UUID userId, String deviceId, String platform, String pushToken, String appVersion) {
		devices.upsert(userId, deviceId, platform, pushToken, appVersion, clock.instant());
	}

	/**
	 * {@code POST /v1/me/consents}. A TERMS or PRIVACY grant must name the document version in force
	 * ({@code GET /v1/app-config} policies); the other consent types have no versioned document yet.
	 */
	@Transactional
	public void recordConsents(UUID userId, List<Grant> grants, List<String> withdrawals) {
		FieldErrors errors = new FieldErrors();
		for (int i = 0; i < grants.size(); i++) {
			Grant grant = grants.get(i);
			String current = switch (grant.type()) {
				case "TERMS" -> appConfig.termsVersion();
				case "PRIVACY" -> appConfig.privacyVersion();
				default -> null;
			};
			if (current != null && !current.equals(grant.documentVersion())) {
				errors.add("grants[" + i + "].documentVersion", "must be the current version " + current);
			}
		}
		errors.throwIfAny();
		var now = clock.instant();
		grants.forEach(grant -> consents.grant(userId, grant.type(), grant.documentVersion(), now));
		withdrawals.forEach(type -> consents.withdraw(userId, type, now));
	}

	private static <T> T pick(T change, T current) {
		return change != null ? change : current;
	}

	public record ProfileChange(String firstName, String lastName, String language, TimeDisplay timeDisplay,
			CalendarDisplay calendarDisplay) {
	}

	public enum PolicyDocument {

		TERMS, PRIVACY

	}

	/** @param change {@code null} when nothing was written about this version */
	public record NewPolicy(PolicyDocument document, String version, PolicyChange change) {
	}

	public record Grant(String type, String documentVersion) {
	}

}
