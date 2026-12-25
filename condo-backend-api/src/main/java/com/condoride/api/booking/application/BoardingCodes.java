package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.NamedParameterSpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

import com.condoride.api.platform.crypto.FieldCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * The PIN and the QR code a passenger boards with (product requirements §13.6).
 *
 * <p>The PIN is stored encrypted, not hashed: the passenger has to read it again, and four digits are guessed from any
 * hash. The QR payload is {@code v1.<base64url JSON {b, r, s, exp}>.<base64url Ed25519 signature>}: booking, ride,
 * seats and expiry in epoch seconds, signed over the ASCII bytes before the second dot, so a driver's phone can check
 * it without a connection.
 *
 * <p>The signing key comes from {@code CONDO_BOARDING_SIGNING_KEY}. Only the {@code local} and {@code test} profiles
 * run without one, with a key that lasts until the restart.
 */
@Component
class BoardingCodes {

	private static final Logger log = LoggerFactory.getLogger(BoardingCodes.class);

	private static final SecureRandom RANDOM = new SecureRandom();

	private static final int SEED_BYTES = 32;

	private final FieldCipher cipher;

	private final JsonMapper json;

	private final KeyPair key;

	BoardingCodes(BookingProperties properties, FieldCipher cipher, JsonMapper json, Environment environment) {
		this.cipher = cipher;
		this.json = json;
		this.key = load(properties.boardingSigningKey(), environment.acceptsProfiles(Profiles.of("local", "test")));
	}

	/** A new random PIN, sealed for this booking. */
	byte[] newPin(UUID bookingId) {
		String pin = "%04d".formatted(RANDOM.nextInt(10_000));
		return cipher.encrypt(pin.getBytes(StandardCharsets.US_ASCII), context(bookingId));
	}

	String pin(UUID bookingId, byte[] sealed) {
		return new String(cipher.decrypt(sealed, context(bookingId)), StandardCharsets.US_ASCII);
	}

	String qrPayload(UUID bookingId, UUID rideId, int seats, Instant expiresAt) {
		Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
		String signed = "v1." + base64.encodeToString(
				json.writeValueAsBytes(new Payload(bookingId, rideId, seats, expiresAt.getEpochSecond())));
		try {
			Signature signature = Signature.getInstance("Ed25519");
			signature.initSign(key.getPrivate());
			signature.update(signed.getBytes(StandardCharsets.US_ASCII));
			return signed + "." + base64.encodeToString(signature.sign());
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("signing a boarding code failed", ex);
		}
	}

	/** Whether this is the booking's PIN. Constant time. */
	boolean isPin(String candidate, UUID bookingId, byte[] sealed) {
		return MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8),
				pin(bookingId, sealed).getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * Whether we signed this payload for this booking and it had not expired at {@code at}. Anything unreadable is just
	 * wrong: the reason must not end up in an error or a log.
	 */
	boolean isQrPayload(String candidate, UUID bookingId, UUID rideId, int seats, Instant at) {
		String[] parts = candidate.split("\\.", -1);
		if (parts.length != 3 || !"v1".equals(parts[0])) {
			return false;
		}
		try {
			Signature signature = Signature.getInstance("Ed25519");
			signature.initVerify(key.getPublic());
			signature.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.UTF_8));
			if (!signature.verify(Base64.getUrlDecoder().decode(parts[2]))) {
				return false;
			}
			Payload payload = json.readValue(Base64.getUrlDecoder().decode(parts[1]), Payload.class);
			return bookingId.equals(payload.b()) && rideId.equals(payload.r()) && seats == payload.s()
					&& at.getEpochSecond() <= payload.exp();
		}
		catch (GeneralSecurityException | IllegalArgumentException | JacksonException ex) {
			return false;
		}
	}

	/**
	 * Lets the driver's phone check a typed PIN without a connection and without showing the PINs. Not a secret: with
	 * four digits everybody who has it can try them all.
	 */
	String pinCheck(UUID bookingId, byte[] sealed) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256")
					.digest((bookingId + ":" + pin(bookingId, sealed)).getBytes(StandardCharsets.US_ASCII)));
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** The 32 bytes of the public key (RFC 8032), base64url without padding. They end its X.509 encoding. */
	String rawPublicKey() {
		byte[] encoded = key.getPublic().getEncoded();
		return Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString(Arrays.copyOfRange(encoded, encoded.length - SEED_BYTES, encoded.length));
	}

	/** For whoever verifies QR payloads. */
	PublicKey publicKey() {
		return key.getPublic();
	}

	private static String context(UUID bookingId) {
		return "booking.bookings.boarding_pin:" + bookingId;
	}

	private static KeyPair load(String base64, boolean development) {
		if (base64 != null && !base64.isBlank()) {
			return keyPair(decode(base64.strip()));
		}
		if (!development) {
			throw new IllegalStateException("condoride.booking.boarding-signing-key (CONDO_BOARDING_SIGNING_KEY) is "
					+ "required: base64 of 32 random bytes");
		}
		log.warn("No boarding signing key configured: using a throwaway key. QR codes will not survive a restart.");
		byte[] seed = new byte[SEED_BYTES];
		RANDOM.nextBytes(seed);
		return keyPair(seed);
	}

	private static byte[] decode(String base64) {
		byte[] seed;
		try {
			seed = Base64.getDecoder().decode(base64);
		}
		catch (IllegalArgumentException ex) {
			// Without the cause: its message can quote the key.
			throw new IllegalStateException("condoride.booking.boarding-signing-key is not valid base64");
		}
		if (seed.length != SEED_BYTES) {
			throw new IllegalStateException("condoride.booking.boarding-signing-key must decode to 32 bytes (Ed25519)");
		}
		return seed;
	}

	/**
	 * An Ed25519 private key is any 32 bytes (RFC 8032). The JDK has no public way to derive the public key from one,
	 * but its generator takes exactly these bytes from its random source; a test compares the result with an example
	 * of the RFC.
	 */
	private static KeyPair keyPair(byte[] seed) {
		try {
			KeyPairGenerator generator = KeyPairGenerator.getInstance("Ed25519");
			generator.initialize(NamedParameterSpec.ED25519, new SecureRandom() {
				@Override
				public void nextBytes(byte[] bytes) {
					if (bytes.length != seed.length) {
						throw new IllegalStateException("unexpected Ed25519 key generation");
					}
					System.arraycopy(seed, 0, bytes, 0, seed.length);
				}
			});
			KeyPair pair = generator.generateKeyPair();
			Arrays.fill(seed, (byte) 0);
			return pair;
		}
		catch (GeneralSecurityException ex) {
			throw new IllegalStateException("cannot load the Ed25519 key", ex);
		}
	}

	private record Payload(UUID b, UUID r, int s, long exp) {
	}

}
