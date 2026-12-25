package com.condoride.api.platform.crypto;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Application-level encryption of single database fields (technical design §20.3): TOTP secrets, licence
 * and ID numbers; payout account numbers later. AES-256-GCM with a random 96-bit nonce per value.
 * <p>
 * Stored layout ({@code bytea}): {@code version (1 byte) || nonce (12 bytes) || ciphertext || tag (16 bytes)}.
 * The version byte names the key, so a future key rotation can tell old values from new ones.
 * <p>
 * Every value is bound to a {@code context} (for example {@code "identity.staff_users.totp_secret:" + id}) passed
 * as GCM associated data: a ciphertext copied to another row or column fails to decrypt.
 */
@Component
public class FieldCipher {

	/**
	 * Development key, publicly known: {@code application-local.yaml} and the tests only. Refused under
	 * {@code staging} and {@code prod}.
	 */
	public static final String DEV_KEY_BASE64 = "TE9DQUwtREVWLU9OTFktZGF0YS1lbmNyeXB0aW9uISE=";

	private static final byte KEY_VERSION = 1;

	private static final int NONCE_BYTES = 12;

	private static final int TAG_BITS = 128;

	private static final SecureRandom RANDOM = new SecureRandom();

	private final SecretKey key;

	/** Derived from {@link #key}, so hashing and encryption never use the same key. */
	private final SecretKey hashKey;

	@Autowired
	FieldCipher(CryptoProperties properties, Environment environment) {
		this(loadKey(properties.dataEncryptionKey(), environment.acceptsProfiles(Profiles.of("prod", "staging"))));
	}

	/** For unit tests. */
	public static FieldCipher withKey(String base64Key) {
		return new FieldCipher(loadKey(base64Key, false));
	}

	private FieldCipher(SecretKey key) {
		this.key = key;
		this.hashKey = new SecretKeySpec(hmac(key, "condoride/field-hash/v1"), "HmacSHA256");
	}

	/**
	 * Keyed one-way hash (HMAC-SHA256, hex) of a value for equality lookups and uniqueness next to its encrypted
	 * column. {@code purpose} separates columns: the same value under two purposes gives unrelated hashes.
	 * Rotating the data key changes every hash, so a rotation must recompute them.
	 */
	public String keyedHash(String value, String purpose) {
		if (purpose == null || purpose.isBlank()) {
			throw new IllegalArgumentException("a hash purpose is required");
		}
		return HexFormat.of().formatHex(hmac(hashKey, purpose + '\u001F' + value));
	}

	private static byte[] hmac(SecretKey key, String value) {
		try {
			Mac mac = Mac.getInstance("HmacSHA256");
			mac.init(key);
			return mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("field hashing failed", ex);
		}
	}

	public byte[] encrypt(byte[] plaintext, String context) {
		byte[] nonce = new byte[NONCE_BYTES];
		RANDOM.nextBytes(nonce);
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
			cipher.updateAAD(aad(context));
			byte[] sealed = cipher.doFinal(plaintext);
			return ByteBuffer.allocate(1 + NONCE_BYTES + sealed.length).put(KEY_VERSION).put(nonce).put(sealed).array();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("field encryption failed", ex);
		}
	}

	/** @throws TamperedException when the value was changed, moved to another context or sealed with another key */
	public byte[] decrypt(byte[] stored, String context) {
		if (stored == null || stored.length < 1 + NONCE_BYTES + TAG_BITS / 8 || stored[0] != KEY_VERSION) {
			throw new TamperedException();
		}
		try {
			Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
			cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, stored, 1, NONCE_BYTES));
			cipher.updateAAD(aad(context));
			return cipher.doFinal(stored, 1 + NONCE_BYTES, stored.length - 1 - NONCE_BYTES);
		}
		catch (AEADBadTagException ex) {
			throw new TamperedException();
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("field decryption failed", ex);
		}
	}

	private static byte[] aad(String context) {
		if (context == null || context.isBlank()) {
			throw new IllegalArgumentException("an encryption context is required");
		}
		return context.getBytes(StandardCharsets.UTF_8);
	}

	private static SecretKey loadKey(String base64, boolean productionLike) {
		if (base64 == null || base64.isBlank()) {
			throw new IllegalStateException(
					"condoride.crypto.data-encryption-key (CONDO_DATA_ENCRYPTION_KEY) is required: base64 of 32 bytes");
		}
		if (productionLike && DEV_KEY_BASE64.equals(base64.strip())) {
			throw new IllegalStateException("the development data-encryption key is not allowed in staging or production");
		}
		byte[] bytes;
		try {
			bytes = Base64.getDecoder().decode(base64.strip());
		}
		catch (IllegalArgumentException ex) {
			throw new IllegalStateException("condoride.crypto.data-encryption-key is not valid base64");
		}
		if (bytes.length != 32) {
			throw new IllegalStateException("condoride.crypto.data-encryption-key must decode to 32 bytes (AES-256)");
		}
		SecretKey key = new SecretKeySpec(bytes, "AES");
		Arrays.fill(bytes, (byte) 0);
		return key;
	}

	/** The stored value does not authenticate. Never includes the value in the message. */
	public static class TamperedException extends RuntimeException {

		TamperedException() {
			super("encrypted field failed authentication");
		}

	}

}
