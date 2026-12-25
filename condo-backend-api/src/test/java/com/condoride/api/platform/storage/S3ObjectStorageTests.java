package com.condoride.api.platform.storage;

import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.util.UUID;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The S3 adapter against the SeaweedFS of {@code infra/docker-compose.yml}. Skipped when it is not running (CI).
 * Uses its own bucket, so it never touches development files.
 */
@EnabledIf("seaweedIsRunning")
class S3ObjectStorageTests {

	private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 1, 2, 3, 4 };

	private static final Duration TTL = Duration.ofMinutes(5);

	private static final StorageProperties PROPERTIES = new StorageProperties(URI.create("http://127.0.0.1:58333"),
			null, "us-east-1", "condoride-test", "condoride-local", "condoride-local-secret");

	private final HttpClient http = HttpClient.newHttpClient();

	private final String key = "uploads/" + UUID.randomUUID();

	private S3Client client;

	private S3Presigner presigner;

	private ObjectStorage storage;

	static boolean seaweedIsRunning() {
		try (Socket socket = new Socket()) {
			socket.connect(new InetSocketAddress("127.0.0.1", 58333), 300);
			return true;
		}
		catch (java.io.IOException ex) {
			return false;
		}
	}

	@BeforeEach
	void connect() {
		S3StorageConfig config = new S3StorageConfig();
		client = config.s3Client(PROPERTIES);
		presigner = config.s3Presigner(PROPERTIES);
		storage = config.objectStorage(client, presigner, PROPERTIES, Clock.systemUTC());
		S3StorageConfig.createBucketIfMissing(client, PROPERTIES.bucket());
		S3StorageConfig.createBucketIfMissing(client, PROPERTIES.bucket());
	}

	@AfterEach
	void close() {
		storage.delete(key);
		client.close();
		presigner.close();
	}

	@Test
	void aPresignedUploadIsStoredCopiedReadBackAndDeleted() throws Exception {
		var upload = storage.presignPut(key, "image/png", PNG.length, TTL);
		assertThat(upload.headers()).containsOnlyKeys("Content-Type");
		assertThat(put(upload.url(), "image/png", PNG)).isEqualTo(200);

		assertThat(storage.head(key)).contains(new ObjectStorage.StoredObject(PNG.length));
		assertThat(storage.firstBytes(key, 8)).hasSize(8).startsWith((byte) 0x89, (byte) 'P');
		String copy = "documents/" + UUID.randomUUID();
		assertThat(storage.copy(key, copy)).isTrue();

		HttpResponse<byte[]> view = http.send(
				HttpRequest.newBuilder(storage.presignGet(copy, "image/png", TTL).url()).build(),
				HttpResponse.BodyHandlers.ofByteArray());
		assertThat(view.statusCode()).isEqualTo(200);
		assertThat(view.body()).isEqualTo(PNG);
		assertThat(view.headers().firstValue("Content-Type")).contains("image/png");

		storage.delete(copy);
		storage.delete(copy);
		assertThat(storage.head(copy)).isEmpty();
	}

	@Test
	void anotherTypeOrLengthOrNoSignatureIsRefused() throws Exception {
		URI url = storage.presignPut(key, "image/png", PNG.length, TTL).url();
		assertThat(put(url, "text/html", PNG)).isEqualTo(403);
		assertThat(put(url, "image/png", new byte[PNG.length + 1])).isEqualTo(403);
		assertThat(storage.head(key)).isEmpty();

		assertThat(put(url, "image/png", PNG)).isEqualTo(200);
		URI unsigned = URI.create("http://127.0.0.1:58333/" + PROPERTIES.bucket() + "/" + key);
		assertThat(http.send(HttpRequest.newBuilder(unsigned).build(), HttpResponse.BodyHandlers.discarding()).statusCode())
			.isEqualTo(HttpURLConnection.HTTP_FORBIDDEN);
	}

	@Test
	void missingObjectsAndAnUnreachableStoreAreToldApart() {
		assertThat(storage.head(key)).isEmpty();
		assertThat(storage.copy(key, "documents/x")).isFalse();
		assertThat(storage.firstBytes(key, 8)).isEmpty();

		StorageProperties down = new StorageProperties(URI.create("http://127.0.0.1:1"), null, "us-east-1", "b", "k", "s");
		S3StorageConfig config = new S3StorageConfig();
		ObjectStorage unreachable = config.objectStorage(config.s3Client(down), presigner, down, Clock.systemUTC());
		assertThatThrownBy(() -> unreachable.head(key)).isInstanceOfSatisfying(ApiException.class,
				ex -> assertThat(ex.code()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE));
	}

	private int put(URI url, String contentType, byte[] body) throws Exception {
		return http.send(HttpRequest.newBuilder(url)
			.header("Content-Type", contentType)
			.PUT(HttpRequest.BodyPublishers.ofByteArray(body))
			.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
	}

}
