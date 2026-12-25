package com.condoride.api.pricing.domain;

import java.math.BigInteger;
import java.util.Random;

import com.condoride.api.pricing.domain.FareCalculator.Adjustment;
import com.condoride.api.pricing.domain.FareCalculator.DistanceRates;
import com.condoride.api.pricing.domain.FareCalculator.Fare;
import com.condoride.api.pricing.domain.FareCalculator.Part;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Integer fares: one half-up rounding at the end, and breakdown lines that add up exactly. */
class FareCalculatorTest {

	private static final DistanceRates RATES = new DistanceRates(2000, 500, 50, 3000, 25_000, 100);

	@Test
	void theDistanceFormulaAddsBaseDistanceAndTime() {
		// 20.00 + 10 km × 5.00 + 20 min × 0.50 = 80.00
		Fare fare = FareCalculator.byDistance(RATES, 10_000, 1200, null);
		assertThat(fare.fareMinor()).isEqualTo(8000);
		assertThat(fare.lines()).containsExactly(new Part("BASE", 2000), new Part("DISTANCE", 5000),
				new Part("TIME", 1000));
	}

	@Test
	void fractionsOfASantimAreKeptUntilTheSingleRounding() {
		// 2021 + 7 m × 5.00/km (3.5) + 30 s × 0.51/min (25.5) = 2050 exactly: the half goes up.
		DistanceRates half = new DistanceRates(2021, 500, 51, 100, 25_000, 100);
		Fare fare = FareCalculator.byDistance(half, 7, 30, null);
		assertThat(fare.fareMinor()).isEqualTo(2100);
		assertThat(fare.lines()).containsExactly(new Part("BASE", 2021), new Part("DISTANCE", 3), new Part("TIME", 26),
				new Part("ROUNDING", 50));
	}

	@Test
	void roundingIsHalfUpToTheStep() {
		assertThat(FareCalculator.fixed(12_049, 100, null).fareMinor()).isEqualTo(12_000);
		assertThat(FareCalculator.fixed(12_050, 100, null).fareMinor()).isEqualTo(12_100);
		assertThat(FareCalculator.fixed(12_049, 1, null).fareMinor()).isEqualTo(12_049);
		// An odd step has no exact middle.
		assertThat(FareCalculator.fixed(4, 3, null).fareMinor()).isEqualTo(3);
		assertThat(FareCalculator.fixed(5, 3, null).fareMinor()).isEqualTo(6);
		// Half a santim below the middle stays down, although the shown lines are whole santim.
		assertThat(FareCalculator.fixed(4099, 100, new Adjustment(-5000, 0, null, null)).fareMinor()).isEqualTo(2000);
		assertThat(FareCalculator.fixed(4100, 100, new Adjustment(-5000, 0, null, null)).fareMinor()).isEqualTo(2100);
	}

	@Test
	void theMinimumAndMaximumAreVisibleLines() {
		Fare low = FareCalculator.byDistance(RATES, 1000, 60, null);
		assertThat(low.fareMinor()).isEqualTo(3000);
		assertThat(low.lines()).containsExactly(new Part("BASE", 2000), new Part("DISTANCE", 500), new Part("TIME", 50),
				new Part("MINIMUM_FARE", 450));
		Fare high = FareCalculator.byDistance(RATES, 60_000, 3600, null);
		assertThat(high.fareMinor()).isEqualTo(25_000);
		assertThat(high.lines()).endsWith(new Part("MAXIMUM_FARE", -10_000));
		// Exactly on a limit: no line.
		assertThat(FareCalculator.byDistance(RATES, 2000, 0, null).lines()).containsExactly(new Part("BASE", 2000),
				new Part("DISTANCE", 1000));
	}

	@Test
	void aDirectionalAdjustmentComesAfterTheLimitsAndKeepsItsOwn() {
		Fare discount = FareCalculator.fixed(12_000, 100, new Adjustment(-1500, 0, null, null));
		assertThat(discount.fareMinor()).isEqualTo(10_200);
		assertThat(discount.lines()).containsExactly(new Part("FIXED_FARE", 12_000), new Part("DIRECTIONAL", -1800));

		assertThat(FareCalculator.fixed(12_000, 100, new Adjustment(1000, 250, null, null)).fareMinor())
			.isEqualTo(13_500);
		// Limits off the step move inwards, so rounding cannot pass them.
		assertThat(FareCalculator.fixed(12_000, 100, new Adjustment(-5000, 0, 9_950L, null)).fareMinor())
			.isEqualTo(10_000);
		assertThat(FareCalculator.fixed(12_000, 100, new Adjustment(5000, 0, null, 14_980L)).fareMinor())
			.isEqualTo(14_900);
		// Never below zero.
		assertThat(FareCalculator.fixed(1000, 100, new Adjustment(-10_000, -500, null, null)).fareMinor()).isZero();
	}

	@Test
	void linesAlwaysAddUpAndTheFareIsTheExactAmountRoundedOnce() {
		Random random = new Random(20261225);
		for (int i = 0; i < 20_000; i++) {
			long step = new long[] { 1, 5, 25, 50, 100, 500 }[random.nextInt(6)];
			long min = step * (1 + random.nextInt(40));
			DistanceRates rates = new DistanceRates(random.nextInt(5000), random.nextInt(3000), random.nextInt(500), min,
					min + step * random.nextInt(400), step);
			int metres = random.nextInt(60_000);
			int seconds = random.nextInt(9000);
			int bps = random.nextInt(8001) - 4000;
			long fixed = random.nextInt(2001) - 1000;
			Fare fare = FareCalculator.byDistance(rates, metres, seconds, new Adjustment(bps, fixed, null, null));

			assertThat(fare.lines().stream().mapToLong(Part::amountMinor).sum()).isEqualTo(fare.fareMinor());
			assertThat(fare.lines()).noneMatch(line -> line.amountMinor() == 0);
			assertThat(fare.fareMinor()).isEqualTo(reference(rates, metres, seconds, bps, fixed));
		}
	}

	/** The same formula as a fraction over 30,000,000 (1000 m × 3 × 10,000 bps), in BigInteger. */
	private static long reference(DistanceRates rates, long metres, long seconds, long bps, long fixed) {
		BigInteger raw = big(rates.baseMinor()).multiply(big(3000))
			.add(big(rates.perKmMinor()).multiply(big(metres * 3)))
			.add(big(rates.perMinuteMinor()).multiply(big(seconds * 50)));
		raw = raw.max(big(rates.minFareMinor() * 3000)).min(big(rates.maxFareMinor() * 3000));
		BigInteger amount = raw.multiply(big(10_000 + bps)).add(big(fixed * 30_000_000)).max(BigInteger.ZERO);
		BigInteger unit = big(rates.stepMinor() * 30_000_000);
		return amount.multiply(big(2)).add(unit).divide(unit.multiply(big(2))).longValueExact() * rates.stepMinor();
	}

	private static BigInteger big(long value) {
		return BigInteger.valueOf(value);
	}

}
