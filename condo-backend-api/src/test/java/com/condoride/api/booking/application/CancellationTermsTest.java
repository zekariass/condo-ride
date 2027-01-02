package com.condoride.api.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.admin.application.Rules.Values;
import com.condoride.api.booking.application.BookingProperties.CancellationPolicy;
import com.condoride.api.booking.application.BookingProperties.OnlinePayments;
import com.condoride.api.booking.application.BookingViews.CancellationPreview;
import com.condoride.api.platform.crypto.FieldCipher;
import com.condoride.api.platform.money.Money;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.jooq.booking.tables.records.BookingsRecord;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CancellationTermsTest {

	private static final Instant DEPARTURE = Instant.parse("2027-01-10T04:00:00Z");

	private static final Instant FREE_UNTIL = DEPARTURE.minus(Duration.ofMinutes(60));

	private static CancellationTerms at(Instant now, CancellationPolicy policy) {
		return new CancellationTerms(
				new BookingProperties(policy, Duration.ofMinutes(5), new Limit(30, Duration.ofMinutes(1)), null,
						Duration.ofHours(3), Duration.ofDays(7),
						new OnlinePayments(Duration.ofMinutes(10), Duration.ofMinutes(2), Duration.ofMinutes(1))),
				key -> new Values(policy.version(),
						Map.of("freeUntilMinutes", policy.freeUntilMinutes(), "feePercent", policy.feePercent())),
				FieldCipher.withKey(FieldCipher.DEV_KEY_BASE64), JsonMapper.builder().build(),
				Clock.fixed(now, ZoneOffset.UTC));
	}

	private static CancellationTerms at(Instant now) {
		return at(now, new CancellationPolicy(1, 60, 50));
	}

	private static BookingsRecord booking(String paymentStatus) {
		return new BookingsRecord().setId(UUID.randomUUID())
			.setCurrency("ETB")
			.setPassengerPayableMinor(12_345L)
			.setPaymentStatus(paymentStatus)
			.setPolicyVersions(at(DEPARTURE).snapshot());
	}

	@Test
	void othersShowThePolicyThatANewBookingGets() {
		assertThat(at(DEPARTURE).current()).isEqualTo(new CancellationTerms.Terms(1, 60, 50, true));
		assertThat(at(DEPARTURE).snapshot().data()).contains("\"version\":1", "\"freeUntilMinutes\":60", "\"feePercent\":50");
	}

	@Test
	void cashIsAlwaysFreeButLateCancellationsCount() {
		BookingsRecord cash = booking("NOT_REQUIRED");
		CancellationPreview early = at(FREE_UNTIL).preview(cash, DEPARTURE);
		assertThat(early.fee()).isEqualTo(Money.etb(0));
		assertThat(early.refund()).isEqualTo(Money.etb(0));
		assertThat(early.freeUntil()).isEqualTo(FREE_UNTIL);
		assertThat(early.countsAgainstPassenger()).isFalse();
		assertThat(early.expiresAt()).isEqualTo(FREE_UNTIL.plusSeconds(300));

		CancellationPreview late = at(FREE_UNTIL.plusMillis(1)).preview(cash, DEPARTURE);
		assertThat(late.fee()).isEqualTo(Money.etb(0));
		assertThat(late.freeUntil()).isNull();
		assertThat(late.countsAgainstPassenger()).isTrue();
	}

	@Test
	void moneyThatWasPaidIsRefundedMinusTheLateFee() {
		BookingsRecord paid = booking("PAID");
		assertThat(at(FREE_UNTIL).preview(paid, DEPARTURE).refund()).isEqualTo(Money.etb(12_345));
		CancellationPreview late = at(DEPARTURE.minusSeconds(60)).preview(paid, DEPARTURE);
		assertThat(late.fee()).isEqualTo(Money.etb(6_173));
		assertThat(late.refund()).isEqualTo(Money.etb(6_172));
	}

	@Test
	void aBookingKeepsThePolicyItWasMadeUnder() {
		BookingsRecord paid = booking("PAID");
		CancellationTerms stricter = at(FREE_UNTIL, new CancellationPolicy(2, 600, 100));
		assertThat(stricter.preview(paid, DEPARTURE).fee()).isEqualTo(Money.etb(0));
	}

	@Test
	void aTokenHoldsForItsBookingItsTimeAndWhatItShowed() {
		BookingsRecord booking = booking("NOT_REQUIRED");
		Instant now = FREE_UNTIL.minusSeconds(120);
		CancellationTerms terms = at(now);
		String token = terms.preview(booking, DEPARTURE).previewToken();
		assertThatCode(() -> terms.requireAgreed(booking, DEPARTURE, token, now.plusSeconds(60)))
			.doesNotThrowAnyException();
		// It was free when shown, and now it would count against the passenger.
		changed(terms, booking, token, FREE_UNTIL.plusSeconds(1));
		changed(terms, booking("NOT_REQUIRED"), token, now);
		changed(terms, booking, token.replaceFirst("^\\d+", Long.toString(now.plusSeconds(9_999).getEpochSecond())), now);
		for (String wrong : new String[] { "", ".", "x", "x.y", token + "0", "." + token }) {
			changed(terms, booking, wrong, now);
		}

		Instant early = FREE_UNTIL.minus(Duration.ofHours(5));
		String expiring = at(early).preview(booking, DEPARTURE).previewToken();
		assertThatCode(() -> terms.requireAgreed(booking, DEPARTURE, expiring, early.plusSeconds(299)))
			.doesNotThrowAnyException();
		changed(terms, booking, expiring, early.plusSeconds(300));
	}

	private static void changed(CancellationTerms terms, BookingsRecord booking, String token, Instant now) {
		assertThatThrownBy(() -> terms.requireAgreed(booking, DEPARTURE, token, now)).isInstanceOf(ApiException.class)
			.extracting(ex -> ((ApiException) ex).code())
			.isEqualTo(ErrorCode.QUOTE_CHANGED);
	}

}
