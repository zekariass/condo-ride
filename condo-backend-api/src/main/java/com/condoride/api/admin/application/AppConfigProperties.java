package com.condoride.api.admin.application;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** {@code condoride.app.*}: values returned by {@code GET /v1/app-config}. */
@Validated
@ConfigurationProperties("condoride.app")
public record AppConfigProperties(
		@NotBlank @Pattern(regexp = "\\d+\\.\\d+\\.\\d+") String minSupportedVersion,
		@NotBlank @Pattern(regexp = "\\d+\\.\\d+\\.\\d+") String latestVersion,
		@NotBlank @Pattern(regexp = "https?://.*[^/]") String websiteUrl,
		@NotBlank String termsVersion,
		@NotBlank String privacyVersion,
		@NotEmpty List<@Valid EmergencyNumber> emergencyNumbers) {

	public record EmergencyNumber(@NotBlank String key, @NotBlank String number) {
	}

}
