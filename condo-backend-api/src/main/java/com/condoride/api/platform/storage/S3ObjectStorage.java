package com.condoride.api.platform.storage;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.awscore.exception.AwsServiceException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

class S3ObjectStorage implements ObjectStorage {

	private static final Logger log = LoggerFactory.getLogger(S3ObjectStorage.class);

	private final S3Client client;

	private final S3Presigner presigner;

	private final String bucket;

	private final Clock clock;

	S3ObjectStorage(S3Client client, S3Presigner presigner, String bucket, Clock clock) {
		this.client = client;
		this.presigner = presigner;
		this.bucket = bucket;
		this.clock = clock;
	}

	@Override
	public PresignedUpload presignPut(String key, String contentType, long sizeBytes, Duration ttl) {
		Instant expiresAt = clock.instant().plus(ttl);
		// Content-Type and Content-Length become signed headers, so any other type or length fails the signature.
		var presigned = presigner.presignPutObject(presign -> presign.signatureDuration(ttl)
			.putObjectRequest(put -> put.bucket(bucket).key(key).contentType(contentType).contentLength(sizeBytes)));
		if (!presigned.signedHeaders().keySet().stream().map(String::toLowerCase).toList()
			.containsAll(List.of("content-type", "content-length"))) {
			throw new IllegalStateException("the presigned upload does not pin content type and length");
		}
		return new PresignedUpload(URI.create(presigned.url().toString()), Map.of("Content-Type", contentType), expiresAt);
	}

	@Override
	public PresignedDownload presignGet(String key, String contentType, Duration ttl) {
		Instant expiresAt = clock.instant().plus(ttl);
		var presigned = presigner.presignGetObject(presign -> presign.signatureDuration(ttl)
			.getObjectRequest(get -> get.bucket(bucket)
				.key(key)
				.responseContentType(contentType)
				.responseContentDisposition("inline")
				.responseCacheControl("private, no-store")));
		return new PresignedDownload(URI.create(presigned.url().toString()), expiresAt);
	}

	@Override
	public Optional<StoredObject> head(String key) {
		return call(() -> Optional
			.of(new StoredObject(client.headObject(request -> request.bucket(bucket).key(key)).contentLength())),
				Optional.empty());
	}

	@Override
	public byte[] firstBytes(String key, int count) {
		return call(() -> client
			.getObjectAsBytes(request -> request.bucket(bucket).key(key).range("bytes=0-" + (count - 1)))
			.asByteArray(), new byte[0]);
	}

	@Override
	public boolean copy(String fromKey, String toKey) {
		return call(() -> {
			client.copyObject(request -> request.sourceBucket(bucket)
				.sourceKey(fromKey)
				.destinationBucket(bucket)
				.destinationKey(toKey));
			return true;
		}, false);
	}

	@Override
	public void delete(String key) {
		call(() -> client.deleteObject(request -> request.bucket(bucket).key(key)), null);
	}

	/** Object not found (404, or 416 for a range of an empty object) gives {@code missing}. */
	private <T> T call(Supplier<T> action, T missing) {
		try {
			return action.get();
		}
		catch (S3Exception ex) {
			if (ex.statusCode() == 416 || (ex.statusCode() == 404 && !"NoSuchBucket".equals(errorCode(ex)))) {
				return missing;
			}
			throw unavailable(ex);
		}
		catch (SdkException ex) {
			throw unavailable(ex);
		}
	}

	private static ApiException unavailable(SdkException ex) {
		log.error("Object storage failed: {} {}", ex.getClass().getSimpleName(),
				ex instanceof AwsServiceException service ? service.statusCode() + " " + errorCode(service) : "");
		return new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
	}

	private static String errorCode(AwsServiceException ex) {
		return ex.awsErrorDetails() == null ? "" : ex.awsErrorDetails().errorCode();
	}

}
