package com.condoride.api.admin.application;

import java.time.LocalDate;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code condoride.app.*}: values returned by {@code GET /v1/app-config}.
 *
 * @param appStoreUrl and {@code playStoreUrl}: the app in the stores; empty while it is not there
 * @param termsChange what is new in {@code termsVersion}, told to people who agreed to an earlier one; {@code null} for
 * the first version. The same for {@code privacyChange}
 */
@Validated
@ConfigurationProperties("condoride.app")
public record AppConfigProperties(
		@NotBlank @Pattern(regexp = "\\d+\\.\\d+\\.\\d+") String minSupportedVersion,
		@NotBlank @Pattern(regexp = "\\d+\\.\\d+\\.\\d+") String latestVersion,
		@NotBlank @Pattern(regexp = "https?://.*[^/]") String websiteUrl,
		@Pattern(regexp = "(https://.+)?") String appStoreUrl,
		@Pattern(regexp = "(https://.+)?") String playStoreUrl,
		@NotBlank String termsVersion,
		@NotBlank String privacyVersion,
		@Valid PolicyChange termsChange,
		@Valid PolicyChange privacyChange,
		@NotEmpty List<@Valid EmergencyNumber> emergencyNumbers) {

	/** @param from the first day it applies to people who already have an account */
	public record PolicyChange(@NotNull LocalDate from, @NotBlank @Size(max = 400) String en,
			@NotBlank @Size(max = 400) String am) {
	}

	public record EmergencyNumber(@NotBlank String key, @NotBlank String number) {
	}

}
