package com.condoride.api.platform.id;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Generates primary keys as UUIDv7 (RFC 9562): a 48-bit Unix millisecond timestamp followed by random bits.
 * Keys are time-ordered, so B-tree indexes stay compact (database design §1).
 */
public final class Ids {

	private static final SecureRandom RANDOM = new SecureRandom();

	private Ids() {
	}

	public static UUID newId() {
		return uuidV7(System.currentTimeMillis());
	}

	static UUID uuidV7(long epochMillis) {
		if (epochMillis < 0 || epochMillis > 0xFFFF_FFFF_FFFFL) {
			throw new IllegalArgumentException("timestamp out of UUIDv7 range");
		}
		long randA = RANDOM.nextInt(1 << 12);
		long randB = RANDOM.nextLong();
		long msb = (epochMillis << 16) | 0x7000L | randA;
		long lsb = (randB & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
		return new UUID(msb, lsb);
	}

	/** The millisecond timestamp embedded in a UUIDv7. */
	public static long timestampOf(UUID id) {
		if (id.version() != 7) {
			throw new IllegalArgumentException("not a UUIDv7");
		}
		return id.getMostSignificantBits() >>> 16;
	}

}
