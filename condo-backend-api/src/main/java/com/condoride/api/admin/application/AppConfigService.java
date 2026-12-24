package com.condoride.api.admin.application;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

/** Builds the client bootstrap configuration (API specification §2.1, {@code GET /v1/app-config}). */
@Service
public class AppConfigService {

	public static final List<String> LANGUAGES = List.of("am", "en");

	private final AppConfigProperties properties;

	private final FeatureFlags flags;

	AppConfigService(AppConfigProperties properties, FeatureFlags flags) {
		this.properties = properties;
		this.flags = flags;
	}

	public AppConfig current() {
		return new AppConfig(properties.minSupportedVersion(), properties.latestVersion(), LANGUAGES, "am",
				flags.clientVisible(), properties.emergencyNumbers(),
				new AppConfig.Policies(properties.termsVersion(), properties.privacyVersion()));
	}

	public record AppConfig(String minSupportedVersion, String latestVersion, List<String> languages,
			String defaultLanguage, Map<String, Boolean> features,
			List<AppConfigProperties.EmergencyNumber> emergencyNumbers, Policies policies) {

		public record Policies(String termsVersion, String privacyVersion) {
		}

	}

}
