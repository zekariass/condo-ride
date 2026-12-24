package com.condoride.api.platform.money;

import java.util.Objects;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonIgnore;

/**
 * An amount in minor units (santim for ETB) and an ISO 4217 currency code.
 * Serialised as {@code {"amountMinor": 12000, "currency": "ETB"}} (API specification §1.2).
 * All arithmetic is integer arithmetic; there are no floating-point amounts anywhere.
 */
public record Money(long amountMinor, String currency) {

	public static final String ETB = "ETB";

	private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

	public Money {
		Objects.requireNonNull(currency, "currency");
		if (!CURRENCY.matcher(currency).matches()) {
			throw new IllegalArgumentException("currency must be an ISO 4217 code");
		}
	}

	public static Money etb(long santim) {
		return new Money(santim, ETB);
	}

	/** Whole birr, for readability in tests and seed data. */
	public static Money birr(long birr) {
		return etb(Math.multiplyExact(birr, 100L));
	}

	public static Money zero(String currency) {
		return new Money(0, currency);
	}

	public Money plus(Money other) {
		requireSameCurrency(other);
		return new Money(Math.addExact(amountMinor, other.amountMinor), currency);
	}

	public Money minus(Money other) {
		requireSameCurrency(other);
		return new Money(Math.subtractExact(amountMinor, other.amountMinor), currency);
	}

	public Money times(long factor) {
		return new Money(Math.multiplyExact(amountMinor, factor), currency);
	}

	/**
	 * The share given in basis points (1 bp = 0.01 %), rounded half away from zero to the minor unit.
	 * Example: 15 % commission of ETB 120.00 is {@code etb(12000).basisPoints(1500)} = ETB 18.00.
	 */
	public Money basisPoints(long bps) {
		long scaled = Math.multiplyExact(amountMinor, bps);
		long quotient = scaled / 10_000;
		long remainder = scaled % 10_000;
		if (Math.abs(remainder) * 2 >= 10_000) {
			quotient += Long.signum(scaled);
		}
		return new Money(quotient, currency);
	}

	@JsonIgnore
	public boolean isNegative() {
		return amountMinor < 0;
	}

	@JsonIgnore
	public boolean isZero() {
		return amountMinor == 0;
	}

	public boolean isGreaterThan(Money other) {
		requireSameCurrency(other);
		return amountMinor > other.amountMinor;
	}

	private void requireSameCurrency(Money other) {
		if (!currency.equals(other.currency)) {
			throw new IllegalArgumentException("currency mismatch: " + currency + " vs " + other.currency);
		}
	}

}
