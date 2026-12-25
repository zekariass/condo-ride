package com.condoride.api.identity.application;

import java.util.Map;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Staff password hashing (technical design §20.1): Argon2id (salt 16 B, hash 32 B, p=1, m=19 MiB, t=2, the OWASP
 * minimum) behind a {@link DelegatingPasswordEncoder}, so each hash carries its algorithm id ({@code {argon2}…})
 * and the algorithm or its parameters can change later; older hashes are upgraded at the next sign-in.
 * Not a bean of type {@link PasswordEncoder}, so Spring Security's own auto-configuration is unaffected.
 */
@Component
class StaffPasswords {

	private static final String ARGON2 = "argon2";

	private static final int MAX_LENGTH = 256;

	private final PasswordEncoder encoder;

	/** Hash of a random password, checked for unknown emails so they take as long as wrong passwords. */
	private final String dummyHash;

	StaffPasswords() {
		this.encoder = new DelegatingPasswordEncoder(ARGON2,
				Map.of(ARGON2, new Argon2PasswordEncoder(16, 32, 1, 19 * 1024, 2), "bcrypt",
						new BCryptPasswordEncoder(12)));
		this.dummyHash = encoder.encode(Secrets.opaqueToken());
	}

	/** @throws IllegalArgumentException when the password is shorter than 12 or longer than 256 characters */
	String hash(String rawPassword) {
		if (rawPassword == null || rawPassword.length() < StaffProperties.MIN_PASSWORD_LENGTH) {
			throw new IllegalArgumentException(
					"staff passwords need at least " + StaffProperties.MIN_PASSWORD_LENGTH + " characters");
		}
		if (rawPassword.length() > MAX_LENGTH) {
			throw new IllegalArgumentException("staff passwords may have at most " + MAX_LENGTH + " characters");
		}
		return encoder.encode(rawPassword);
	}

	boolean matches(String rawPassword, String hash) {
		return encoder.matches(rawPassword, hash);
	}

	/** Spends the same work as a real check, for an account that does not exist. Always {@code false}. */
	boolean matchesNothing(String rawPassword) {
		encoder.matches(rawPassword, dummyHash);
		return false;
	}

	boolean needsRehash(String hash) {
		return encoder.upgradeEncoding(hash);
	}

}
