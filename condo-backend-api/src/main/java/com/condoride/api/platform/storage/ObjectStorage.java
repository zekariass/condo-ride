package com.condoride.api.platform.storage;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * Private object storage (technical design §4, §20.3). Clients never get credentials: they read and write single
 * objects through short-lived presigned URLs. Keys are random and must not contain personal data, because they show
 * up in URLs and access logs. An unreachable store is {@code SERVICE_UNAVAILABLE}.
 */
public interface ObjectStorage {

	/** A URL that accepts exactly one kind of request: PUT with this content type and exactly this many bytes. */
	PresignedUpload presignPut(String key, String contentType, long sizeBytes, Duration ttl);

	/** A URL that shows the object inline with this content type, whatever type it was stored with. */
	PresignedDownload presignGet(String key, String contentType, Duration ttl);

	Optional<StoredObject> head(String key);

	/** The first {@code count} bytes, fewer if the object is shorter. */
	byte[] firstBytes(String key, int count);

	/** Server-side copy. @return {@code false} when there is no such source object */
	boolean copy(String fromKey, String toKey);

	/** Deleting an object that does not exist is not an error. */
	void delete(String key);

	/** @param headers what the client must send, besides the ones every HTTP client sets itself (Host, Content-Length) */
	record PresignedUpload(URI url, Map<String, String> headers, Instant expiresAt) {
	}

	record PresignedDownload(URI url, Instant expiresAt) {
	}

	record StoredObject(long sizeBytes) {
	}

}
