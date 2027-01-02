package com.condoride.api.booking.application;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.condoride.api.admin.application.Rules.Values;
import com.condoride.api.admin.application.Rules;
import com.condoride.api.booking.application.BookingProperties.CancellationPolicy;
import com.condoride.api.booking.application.BookingTypes.PaymentStatus;
import com.condoride.api.booking.application.BookingViews.CancellationPreview;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.jooq.JSONB;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/**
 * What a passenger's cancellation costs, under the policy the booking was made with (product requirements §13.7). The
 * preview token is an HMAC over the booking, the outcome shown and an expiry, so what the passenger agreed to is what
 * happens, and nothing has to be stored.
 */
@Component
public class CancellationTerms {

	private static final String TOKEN_PURPOSE = "booking.cancellation-preview";

	/** The {@link com.condoride.api.admin.application.Rule} with the policy for new bookings. */
	static final String RULE = "cancellation";

	private final BookingProperties properties;

	private final Rules rules;

	private final FieldCipher cipher;

	private final JsonMapper json;

	private final Clock clock;

	CancellationTerms(BookingProperties properties, Rules rules, FieldCipher cipher, JsonMapper json, Clock clock) {
		this.properties = properties;
		this.rules = rules;
		this.cipher = cipher;
		this.json = json;
		this.clock = clock;
	}

	/** The policy a booking made now gets. Whoever shows it before the booking reads it here. */
	public Terms current() {
		CancellationPolicy policy = policy();
		// Not a setting: cash never passes through the platform, so there is nothing to keep back.
		return new Terms(policy.version(), policy.freeUntilMinutes(), policy.feePercent(), true);
	}

	private CancellationPolicy policy() {
		Values now = rules.current(RULE);
		return new CancellationPolicy(now.version(), now.get("freeUntilMinutes"), now.get("feePercent"));
	}

	/** For {@code bookings.policy_versions}: with the values, so that a booking keeps what the passenger was shown. */
	JSONB snapshot() {
		return JSONB.valueOf(json.writeValueAsString(new Policies(policy())));
	}

	CancellationPreview preview(BookingsRecord booking, Instant departureAt) {
		Instant now = clock.instant();
		Outcome outcome = outcome(booking, departureAt, now);
		Instant expiresAt = Instant.ofEpochSecond(now.plus(properties.cancellationPreviewTtl()).getEpochSecond());
		return new CancellationPreview(token(booking.getId(), outcome, expiresAt.getEpochSecond()), expiresAt,
				outcome.fee(), outcome.refund(), now.isAfter(outcome.freeUntil()) ? null : outcome.freeUntil(),
				outcome.late());
	}

	/**
	 * {@code QUOTE_CHANGED} unless the token is unexpired and cancelling still means what its preview said.
	 *
	 * @return the fee that the passenger agreed to
	 */
	Money requireAgreed(BookingsRecord booking, Instant departureAt, String token, Instant now) {
		long expiresAt;
		try {
			expiresAt = Long.parseLong(token.substring(0, Math.max(0, token.indexOf('.'))));
		}
		catch (NumberFormatException ex) {
			throw new ApiException(ErrorCode.QUOTE_CHANGED);
		}
		Outcome outcome = outcome(booking, departureAt, now);
		String expected = token(booking.getId(), outcome, expiresAt);
		if (expiresAt <= now.getEpochSecond() || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
				token.getBytes(StandardCharsets.UTF_8))) {
			throw new ApiException(ErrorCode.QUOTE_CHANGED);
		}
		return outcome.fee();
	}

	/** Whether cancelling now costs nothing and does not count against the passenger. */
	boolean free(BookingsRecord booking, Instant departureAt, Instant now) {
		Outcome outcome = outcome(booking, departureAt, now);
		return !outcome.late() && outcome.fee().amountMinor() == 0;
	}

	/** Only money that was paid can be kept or given back, so both are zero for cash. */
	private Outcome outcome(BookingsRecord booking, Instant departureAt, Instant now) {
		if (BookingStatus.PENDING_DRIVER_APPROVAL.name().equals(booking.getStatus())) {
			// Taking back a request the driver has not accepted: nothing was promised or paid.
			Money nothing = Money.zero(booking.getCurrency());
			return new Outcome(nothing, nothing, booking.getDriverResponseExpiresAt(), false);
		}
		if (BookingStatus.HELD.name().equals(booking.getStatus())) {
			// Nothing was paid, and money that comes after all goes back.
			Money nothing = Money.zero(booking.getCurrency());
			return new Outcome(nothing, nothing, booking.getHoldExpiresAt(), false);
		}
		CancellationPolicy policy = json.readValue(booking.getPolicyVersions().data(), Policies.class).cancellation();
		Instant freeUntil = departureAt.minus(Duration.ofMinutes(policy.freeUntilMinutes()));
		boolean late = now.isAfter(freeUntil);
		Money zero = Money.zero(booking.getCurrency());
		if (!PaymentStatus.PAID.name().equals(booking.getPaymentStatus())) {
			return new Outcome(zero, zero, freeUntil, late);
		}
		Money paid = new Money(booking.getPassengerPayableMinor(), booking.getCurrency());
		Money fee = late ? paid.basisPoints(policy.feePercent() * 100L) : zero;
		return new Outcome(fee, paid.minus(fee), freeUntil, late);
	}

	private String token(UUID bookingId, Outcome outcome, long expiresAtSecond) {
		String shown = String.join("|", bookingId.toString(), Long.toString(outcome.fee().amountMinor()),
				Long.toString(outcome.refund().amountMinor()), Boolean.toString(outcome.late()),
				Long.toString(expiresAtSecond));
		return expiresAtSecond + "." + cipher.keyedHash(shown, TOKEN_PURPOSE);
	}

	/**
	 * @param freeUntilMinutes free until this long before departure
	 * @param feePercent of what the passenger paid, afterwards
	 * @param cashFree cash bookings never cost a fee; late ones still count against the passenger
	 */
	public record Terms(int version, int freeUntilMinutes, int feePercent, boolean cashFree) {
	}

	private record Outcome(Money fee, Money refund, Instant freeUntil, boolean late) {
	}

	/** Other policies of the booking (no-show, detour) join it here. */
	private record Policies(CancellationPolicy cancellation) {
	}

}
