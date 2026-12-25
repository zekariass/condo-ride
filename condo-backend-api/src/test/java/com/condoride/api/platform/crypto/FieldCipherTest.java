package com.condoride.api.platform.crypto;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FieldCipherTest {

	private static final String OTHER_KEY = Base64.getEncoder().encodeToString(new byte[32]);

	private final FieldCipher cipher = FieldCipher.withKey(FieldCipher.DEV_KEY_BASE64);

	@Test
	void roundTrips() {
		byte[] plain = "licence 12345678".getBytes(StandardCharsets.UTF_8);
		byte[] sealed = cipher.encrypt(plain, "test:1");
		assertThat(sealed).hasSize(1 + 12 + plain.length + 16);
		assertThat(cipher.decrypt(sealed, "test:1")).isEqualTo(plain);
		// A fresh nonce every time.
		assertThat(cipher.encrypt(plain, "test:1")).isNotEqualTo(sealed);
	}

	@Test
	void detectsTampering() {
		byte[] sealed = cipher.encrypt("secret".getBytes(StandardCharsets.UTF_8), "test:1");
		for (int i = 0; i < sealed.length; i++) {
			byte[] tampered = sealed.clone();
			tampered[i] ^= 0x01;
			assertThatThrownBy(() -> cipher.decrypt(tampered, "test:1")).isInstanceOf(FieldCipher.TamperedException.class);
		}
		byte[] truncated = java.util.Arrays.copyOf(sealed, sealed.length - 1);
		assertThatThrownBy(() -> cipher.decrypt(truncated, "test:1")).isInstanceOf(FieldCipher.TamperedException.class);
	}

	@Test
	void aValueMovedToAnotherContextOrKeyDoesNotDecrypt() {
		byte[] sealed = cipher.encrypt("secret".getBytes(StandardCharsets.UTF_8), "test:1");
		assertThatThrownBy(() -> cipher.decrypt(sealed, "test:2")).isInstanceOf(FieldCipher.TamperedException.class);
		assertThatThrownBy(() -> FieldCipher.withKey(OTHER_KEY).decrypt(sealed, "test:1"))
			.isInstanceOf(FieldCipher.TamperedException.class);
	}

	@Test
	void refusesMissingOrMalformedKeys() {
		assertThatThrownBy(() -> FieldCipher.withKey("")).isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("CONDO_DATA_ENCRYPTION_KEY");
		assertThatThrownBy(() -> FieldCipher.withKey(Base64.getEncoder().encodeToString(new byte[16])))
			.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> FieldCipher.withKey("not base64!")).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void refusesTheDevelopmentKeyInProduction() {
		MockEnvironment prod = new MockEnvironment();
		prod.setActiveProfiles("prod");
		assertThatThrownBy(() -> new FieldCipher(new CryptoProperties(FieldCipher.DEV_KEY_BASE64), prod))
			.isInstanceOf(IllegalStateException.class);
		assertThat(new FieldCipher(new CryptoProperties(OTHER_KEY), prod)).isNotNull();
	}

	@Test
	void keyedHashesDependOnTheKeyThePurposeAndTheValue() {
		FieldCipher cipher = FieldCipher.withKey(FieldCipher.DEV_KEY_BASE64);
		String hash = cipher.keyedHash("AA123", "licence");
		assertThat(hash).matches("[0-9a-f]{64}").isEqualTo(cipher.keyedHash("AA123", "licence"));
		assertThat(hash).isNotEqualTo(cipher.keyedHash("AA124", "licence"))
			.isNotEqualTo(cipher.keyedHash("AA123", "national-id"))
			.isNotEqualTo(FieldCipher.withKey(java.util.Base64.getEncoder().encodeToString(new byte[32]))
				.keyedHash("AA123", "licence"));
	}

}
