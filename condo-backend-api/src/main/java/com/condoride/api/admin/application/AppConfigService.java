package com.condoride.api.admin.application;

import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.annotations.media.Schema;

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
				new AppConfig.Policies(properties.termsVersion(), properties.privacyVersion()), properties.websiteUrl(),
				whenSet(properties.appStoreUrl()), whenSet(properties.playStoreUrl()));
	}

	private static String whenSet(String url) {
		return url == null || url.isBlank() ? null : url;
	}

	public record AppConfig(String minSupportedVersion, String latestVersion, List<String> languages,
			String defaultLanguage, Map<String, Boolean> features,
			List<AppConfigProperties.EmergencyNumber> emergencyNumbers, Policies policies,
			@Schema(description = "Without a slash at the end; its pages are /{language}/terms and /{language}/privacy") String websiteUrl,
			@Schema(types = { "string", "null" }, description = "The app in the App Store; absent while it is not there") String appStoreUrl,
			@Schema(types = { "string", "null" }) String playStoreUrl) {

		public record Policies(String termsVersion, String privacyVersion) {
		}

	}

}
