package com.condoride.api.platform.storage;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Object storage of the integration tests. The real adapter is checked in {@link S3ObjectStorageTests}. */
@Component
@ConditionalOnProperty(name = "condoride.storage.provider", havingValue = "in-memory-test")
public class InMemoryObjectStorage implements ObjectStorage {

	private static final String BASE = "https://storage.test/";

	private final Map<String, byte[]> objects = new ConcurrentHashMap<>();

	/** What the client does with an upload URL. Nothing is enforced here, so tests can also send wrong files. */
	public void put(String url, byte[] content) {
		objects.put(url.substring(BASE.length()), content);
	}

	public boolean contains(String key) {
		return objects.containsKey(key);
	}

	public int size() {
		return objects.size();
	}

	@Override
	public PresignedUpload presignPut(String key, String contentType, long sizeBytes, Duration ttl) {
		return new PresignedUpload(URI.create(BASE + key), Map.of("Content-Type", contentType), Instant.now().plus(ttl));
	}

	@Override
	public PresignedDownload presignGet(String key, String contentType, Duration ttl) {
		return new PresignedDownload(URI.create(BASE + key), Instant.now().plus(ttl));
	}

	@Override
	public Optional<StoredObject> head(String key) {
		return Optional.ofNullable(objects.get(key)).map(content -> new StoredObject(content.length));
	}

	@Override
	public byte[] firstBytes(String key, int count) {
		byte[] content = objects.getOrDefault(key, new byte[0]);
		return Arrays.copyOf(content, Math.min(count, content.length));
	}

	@Override
	public boolean copy(String fromKey, String toKey) {
		byte[] content = objects.get(fromKey);
		if (content != null) {
			objects.put(toKey, content);
		}
		return content != null;
	}

	@Override
	public void delete(String key) {
		objects.remove(key);
	}

}
