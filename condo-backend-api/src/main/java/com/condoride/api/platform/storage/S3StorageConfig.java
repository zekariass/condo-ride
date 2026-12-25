package com.condoride.api.platform.storage;

import java.time.Clock;
import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** The S3 adapter: path-style addressing, because self-hosted stores have no per-bucket host names. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "condoride.storage.provider", havingValue = "s3")
class S3StorageConfig {

	private static final Logger log = LoggerFactory.getLogger(S3StorageConfig.class);

	@Bean
	S3Client s3Client(StorageProperties properties) {
		return S3Client.builder()
			.endpointOverride(properties.endpoint())
			.region(Region.of(properties.region()))
			.credentialsProvider(credentials(properties))
			.forcePathStyle(true)
			// Stores other than AWS often lack the newer default checksums.
			.requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
			.responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
			.httpClientBuilder(UrlConnectionHttpClient.builder()
				.connectionTimeout(Duration.ofSeconds(2))
				.socketTimeout(Duration.ofSeconds(10)))
			.overrideConfiguration(override -> override.apiCallTimeout(Duration.ofSeconds(20)))
			.build();
	}

	@Bean
	S3Presigner s3Presigner(StorageProperties properties) {
		return S3Presigner.builder()
			.endpointOverride(properties.presignEndpoint())
			.region(Region.of(properties.region()))
			.credentialsProvider(credentials(properties))
			.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build())
			.build();
	}

	@Bean
	ObjectStorage objectStorage(S3Client client, S3Presigner presigner, StorageProperties properties, Clock clock) {
		return new S3ObjectStorage(client, presigner, properties.bucket(), clock);
	}

	/** Elsewhere the bucket and its access policy are part of the infrastructure. */
	@Bean
	@Profile("local")
	ApplicationRunner localBucket(S3Client client, StorageProperties properties) {
		return args -> {
			try {
				createBucketIfMissing(client, properties.bucket());
			}
			catch (SdkException ex) {
				log.warn("Object storage at {} is not ready ({}); document uploads will fail until it is",
						properties.endpoint(), ex.getClass().getSimpleName());
			}
		};
	}

	static void createBucketIfMissing(S3Client client, String bucket) {
		try {
			client.headBucket(request -> request.bucket(bucket));
		}
		catch (NoSuchBucketException ex) {
			client.createBucket(request -> request.bucket(bucket));
		}
		catch (S3Exception ex) {
			if (ex.statusCode() != 404) {
				throw ex;
			}
			client.createBucket(request -> request.bucket(bucket));
		}
	}

	private static StaticCredentialsProvider credentials(StorageProperties properties) {
		return StaticCredentialsProvider
			.create(AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
	}

}
