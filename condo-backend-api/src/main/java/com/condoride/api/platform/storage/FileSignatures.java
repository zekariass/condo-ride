package com.condoride.api.platform.storage;

import java.util.Arrays;
import java.util.Optional;

/** Recognises the accepted file types by their first bytes; the declared content type proves nothing. */
public final class FileSignatures {

	/** How many leading bytes {@link #contentTypeOf} needs. */
	public static final int LENGTH = 8;

	private static final byte[] JPEG = { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF };

	private static final byte[] PNG = { (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' };

	private static final byte[] PDF = { '%', 'P', 'D', 'F', '-' };

	private FileSignatures() {
	}

	public static Optional<String> contentTypeOf(byte[] head) {
		if (startsWith(head, JPEG)) {
			return Optional.of("image/jpeg");
		}
		if (startsWith(head, PNG)) {
			return Optional.of("image/png");
		}
		return startsWith(head, PDF) ? Optional.of("application/pdf") : Optional.empty();
	}

	private static boolean startsWith(byte[] head, byte[] signature) {
		return head.length >= signature.length && Arrays.equals(head, 0, signature.length, signature, 0, signature.length);
	}

}
