package com.condoride.api.identity.application;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TotpTest {

	/** RFC 6238 appendix B, SHA-1 key, last 6 of the 8 published digits. */
	private static final byte[] RFC_KEY = "12345678901234567890".getBytes(StandardCharsets.US_ASCII);

	@Test
	void matchesTheRfc6238TestVectors() {
		assertThat(Totp.code(RFC_KEY, Totp.step(Instant.ofEpochSecond(59)))).isEqualTo("287082");
		assertThat(Totp.code(RFC_KEY, Totp.step(Instant.ofEpochSecond(1111111109)))).isEqualTo("081804");
		assertThat(Totp.code(RFC_KEY, Totp.step(Instant.ofEpochSecond(1111111111)))).isEqualTo("050471");
		assertThat(Totp.code(RFC_KEY, Totp.step(Instant.ofEpochSecond(1234567890)))).isEqualTo("005924");
		assertThat(Totp.code(RFC_KEY, Totp.step(Instant.ofEpochSecond(2000000000)))).isEqualTo("279037");
	}

	@Test
	void acceptsOneStepOfDriftEitherWay() {
		Instant now = Instant.ofEpochSecond(1_800_000_000L);
		long step = Totp.step(now);
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step - 1), now, null)).hasValue(step - 1);
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step), now, null)).hasValue(step);
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step + 1), now, null)).hasValue(step + 1);
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step - 2), now, null)).isEmpty();
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step + 2), now, null)).isEmpty();
	}

	@Test
	void rejectsAStepAtOrBeforeTheLastAcceptedOne() {
		Instant now = Instant.ofEpochSecond(1_800_000_000L);
		long step = Totp.step(now);
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step), now, step)).isEmpty();
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step - 1), now, step - 1)).isEmpty();
		assertThat(Totp.match(RFC_KEY, Totp.code(RFC_KEY, step + 1), now, step)).hasValue(step + 1);
	}

	@Test
	void rejectsMalformedCodes() {
		Instant now = Instant.now();
		assertThat(Totp.match(RFC_KEY, null, now, null)).isEmpty();
		assertThat(Totp.match(RFC_KEY, "12345", now, null)).isEmpty();
		assertThat(Totp.match(RFC_KEY, "12345a", now, null)).isEmpty();
	}

	@Test
	void encodesSecretsAsUnpaddedBase32() {
		assertThat(Totp.base32("foobar".getBytes(StandardCharsets.US_ASCII))).isEqualTo("MZXW6YTBOI");
		assertThat(Totp.base32(Totp.newSecret())).hasSize(32).matches("^[A-Z2-7]+$");
	}

	@Test
	void buildsAKeyUriForAuthenticatorApps() {
		assertThat(Totp.otpauthUri("MZXW6YTBOI", "hana@condoride.et")).isEqualTo(
				"otpauth://totp/Condo%20Ride:hana%40condoride.et?secret=MZXW6YTBOI&issuer=Condo%20Ride&algorithm=SHA1&digits=6&period=30");
	}

	@Test
	void hashesPasswordsWithArgon2idAndEnforcesTheMinimumLength() {
		StaffPasswords passwords = new StaffPasswords();
		String hash = passwords.hash("a long enough password");
		assertThat(hash).startsWith("{argon2}$argon2id$v=19$m=19456,t=2,p=1$");
		assertThat(passwords.matches("a long enough password", hash)).isTrue();
		assertThat(passwords.matches("a long enough passworD", hash)).isFalse();
		assertThat(passwords.needsRehash(hash)).isFalse();
		assertThat(passwords.matchesNothing("anything")).isFalse();
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> passwords.hash("elevenchars"))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
