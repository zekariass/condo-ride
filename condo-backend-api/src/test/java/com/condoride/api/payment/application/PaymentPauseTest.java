package com.condoride.api.payment.application;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.condoride.api.payment.application.PaymentCodes.Provider;
import com.condoride.api.platform.metrics.Tally;
import com.condoride.api.platform.ratelimit.RateLimiter.Limit;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PaymentPauseTest {

	private static final Instant START = Instant.parse("2027-01-01T09:00:00Z");

	/** Long after the last check, so that it changes nothing. */
	private static final Instant LATER = START.plus(Duration.ofDays(30));

	private final PaymentChecks checks = new PaymentChecks(null, List.of(), List.of(),
			new PaymentsProperties(false, Provider.ARIFPAY, 100, 7_500_000, URI.create("https://example.test"), Duration.ofMinutes(30),
					Duration.ofSeconds(30), Duration.ofHours(1), Duration.ofHours(72), Duration.ofSeconds(5),
					Duration.ofMinutes(1), false, new Limit(1, Duration.ofHours(1)), new Limit(1, Duration.ofHours(1))),
			null, null, Clock.systemUTC(), new Tally(new SimpleMeterRegistry()));

	private Duration pauseAfter(Duration age) {
		Instant now = START.plus(age);
		return Duration.between(now, checks.next(START, LATER, now));
	}

	@Test
	void thePausesGrowWithTheAgeOfThePayment() {
		assertThat(pauseAfter(Duration.ZERO)).isEqualTo(Duration.ofSeconds(30));
		assertThat(pauseAfter(Duration.ofSeconds(30))).isEqualTo(Duration.ofSeconds(30));
		assertThat(pauseAfter(Duration.ofMinutes(10))).isEqualTo(Duration.ofMinutes(5));
		assertThat(pauseAfter(Duration.ofHours(1))).isEqualTo(Duration.ofMinutes(30));
		assertThat(pauseAfter(Duration.ofHours(5))).isEqualTo(Duration.ofHours(1));
	}

	@Test
	void theLastCheckIsAfterThreeDays() {
		assertThat(pauseAfter(Duration.ofHours(72).minusMinutes(10))).isEqualTo(Duration.ofMinutes(10));
		assertThat(checks.next(START, LATER, START.plus(Duration.ofHours(72)))).isNull();
	}

	/** A seat is given up when its time is over, so that is when the answer is needed most. */
	@Test
	void theProviderIsAskedExactlyWhenTheTimeToPayIsOver() {
		Instant over = START.plus(Duration.ofMinutes(10));
		assertThat(checks.next(START, over, START.plus(Duration.ofMinutes(8)))).isEqualTo(over);
		assertThat(checks.next(START, over, over)).isEqualTo(over.plus(Duration.ofMinutes(5)));
	}

	/** So few that nobody minds: about a hundred for a payment that never comes. */
	@Test
	void aPaymentThatNeverComesIsNotAskedAboutTooOften() {
		int asked = 0;
		for (Instant at = START.plusSeconds(30); at != null; at = checks.next(START, LATER, at)) {
			asked++;
		}
		assertThat(asked).isBetween(70, 110);
	}

}
