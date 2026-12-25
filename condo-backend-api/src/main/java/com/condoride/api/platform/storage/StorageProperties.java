package com.condoride.api.platform.storage;

import java.net.URI;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * S3-compatible object storage ({@code CONDO_S3_*}).
 *
 * @param endpoint where the API reaches the store
 * @param publicEndpoint where phones and browsers reach it, for presigned URLs; the endpoint when not set
 * @param bucket a private bucket. It must exist already, except under the {@code local} profile
 */
@Validated
@ConditionalOnProperty(name = "condoride.storage.provider", havingValue = "s3")
@ConfigurationProperties("condoride.storage")
record StorageProperties(@NotNull URI endpoint, URI publicEndpoint, @NotBlank String region, @NotBlank String bucket,
		@NotBlank String accessKey, @NotBlank String secretKey) {

	URI presignEndpoint() {
		return publicEndpoint == null || publicEndpoint.toString().isBlank() ? endpoint : publicEndpoint;
	}

	/** Never print the keys. */
	@Override
	public String toString() {
		return "StorageProperties[endpoint=" + endpoint + ", bucket=" + bucket + "]";
	}

}
