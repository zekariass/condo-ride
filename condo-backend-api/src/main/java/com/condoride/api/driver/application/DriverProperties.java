package com.condoride.api.driver.application;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import com.condoride.api.driver.domain.DocumentType;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Driver onboarding settings ({@code condoride.driver}).
 *
 * @param uploadUrlTtl how long a presigned upload URL works
 * @param viewUrlTtl how long an officer's link to a document works
 * @param uploadsPerDriver new documents per driver; also slows down guessing of other people's document numbers
 * @param operatorTypes by code, in display order (product requirements §9.2)
 */
@Validated
@ConfigurationProperties("condoride.driver")
public record DriverProperties(@NotNull Duration uploadUrlTtl, @NotNull Duration viewUrlTtl,
		@NotNull Limit uploadsPerDriver,
		@NotEmpty Map<@Pattern(regexp = "^[A-Z][A-Z0-9_]{1,39}$") String, @Valid OperatorTypeSettings> operatorTypes) {

	public record OperatorTypeSettings(boolean enabled, @NotBlank String nameEn, @NotBlank String nameAm,
			@NotEmpty List<@Pattern(regexp = "^[A-Z][A-Z0-9_]{1,31}$") String> vehicleCategories,
			@NotEmpty List<@NotNull DocumentType> requiredDocuments) {
	}

}
