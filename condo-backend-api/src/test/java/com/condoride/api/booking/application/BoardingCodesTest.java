package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.security.Signature;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import com.condoride.api.booking.application.BookingProperties.CancellationPolicy;
import com.condoride.api.booking.application.BookingProperties.OnlinePayments;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BoardingCodesTest {

	/** RFC 8032 §7.1, test 1. */
	private static final String SEED = "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60";

	private static final String PUBLIC = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static BoardingCodes codes(String key, String... profiles) {
		MockEnvironment environment = new MockEnvironment();
		environment.setActiveProfiles(profiles);
		return new BoardingCodes(
				new BookingProperties(new CancellationPolicy(1, 60, 50), Duration.ofMinutes(5),
						new Limit(30, Duration.ofMinutes(1)), key, Duration.ofHours(3),
						Duration.ofDays(7), new OnlinePayments(Duration.ofMinutes(10), Duration.ofMinutes(2), Duration.ofMinutes(1))),
				FieldCipher.withKey(FieldCipher.DEV_KEY_BASE64), JSON, environment);
	}

	private static String base64(String hex) {
		return Base64.getEncoder().encodeToString(HexFormat.of().parseHex(hex));
	}

	@Test
	void theConfiguredKeyIsAnOrdinaryEd25519Key() throws Exception {
		BoardingCodes codes = codes(base64(SEED), "prod");
		byte[] encoded = codes.publicKey().getEncoded();
		assertThat(HexFormat.of().formatHex(Arrays.copyOfRange(encoded, encoded.length - 32, encoded.length)))
			.isEqualTo(PUBLIC);

		UUID booking = UUID.randomUUID();
		UUID ride = UUID.randomUUID();
		String[] parts = codes.qrPayload(booking, ride, 2, Instant.ofEpochSecond(1_800_000_000)).split("\\.");
		assertThat(parts).hasSize(3);
		assertThat(parts[0]).isEqualTo("v1");
		JsonNode payload = JSON.readTree(Base64.getUrlDecoder().decode(parts[1]));
		assertThat(payload.propertyNames()).containsExactlyInAnyOrder("b", "r", "s", "exp");
		assertThat(payload.get("b").asString()).isEqualTo(booking.toString());
		assertThat(payload.get("r").asString()).isEqualTo(ride.toString());
		assertThat(payload.get("s").asInt()).isEqualTo(2);
		assertThat(payload.get("exp").asLong()).isEqualTo(1_800_000_000);
		Signature signature = Signature.getInstance("Ed25519");
		signature.initVerify(codes.publicKey());
		signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
		assertThat(signature.verify(Base64.getUrlDecoder().decode(parts[2]))).isTrue();
	}

	@Test
	void onlyDevelopmentRunsWithoutAKey() {
		assertThat(codes("", "local").publicKey()).isNotEqualTo(codes(null, "test").publicKey());
		assertThatThrownBy(() -> codes("", "prod")).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("CONDO_BOARDING_SIGNING_KEY");
		assertThatThrownBy(() -> codes(null)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void aWrongKeyIsRefusedWithoutQuotingIt() {
		assertThatThrownBy(() -> codes("not*base64", "local")).isInstanceOf(IllegalStateException.class)
			.hasMessageNotContaining("not*base64")
			.hasNoCause();
		assertThatThrownBy(() -> codes(base64("00ff"), "local")).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("32 bytes");
	}

	@Test
	void aPinHasFourDigitsAndBelongsToItsBooking() {
		BoardingCodes codes = codes("", "test");
		UUID booking = UUID.randomUUID();
		for (int i = 0; i < 50; i++) {
			byte[] sealed = codes.newPin(booking);
			assertThat(codes.pin(booking, sealed)).matches("\\d{4}");
			assertThatThrownBy(() -> codes.pin(UUID.randomUUID(), sealed))
				.isInstanceOf(FieldCipher.TamperedException.class);
		}
	}

}
