package com.condoride.api;

import java.util.concurrent.atomic.AtomicInteger;

/** Phone numbers and plates for tests. A run has one database, where random ones would now and then be the same. */
public final class TestNumbers {

	private static final AtomicInteger NUMBERS = new AtomicInteger(10_000_000);

	private static final AtomicInteger BLOCKS = new AtomicInteger(8000);

	private TestNumbers() {
	}

	/** Eight digits no other test gets, for a phone number. The last five or six do for a plate. */
	public static int next() {
		return NUMBERS.getAndIncrement();
	}

	/** Four digits no other test gets, for one that counts through the other four of a phone number itself. */
	public static int block() {
		return BLOCKS.getAndIncrement();
	}

}
