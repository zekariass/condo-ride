package com.condoride.api.settlement.domain;

import java.time.Instant;

import com.condoride.api.settlement.domain.CashRule.Restriction;
import com.condoride.api.settlement.domain.CashRule.Verdict;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class CashRuleTest {

	private static final Instant NOW = Instant.parse("2026-10-05T09:00:00Z");

	private static final CashLimits LIMITS = new CashLimits(10, 100_000);

	private static Verdict judge(int rides, long amount, Instant overrideUntil) {
		return CashRule.judge(rides, amount, LIMITS, overrideUntil, 80, NOW);
	}

	@Test
	void reachingEitherLimitIsEnough() {
		assertThat(judge(9, 99_999, null).restriction()).isNull();
		assertThat(judge(10, 1, null).restriction()).isEqualTo(Restriction.MAX_RIDES);
		assertThat(judge(1, 100_000, null).restriction()).isEqualTo(Restriction.MAX_AMOUNT);
		assertThat(judge(11, 100_001, null).restriction()).isEqualTo(Restriction.BOTH);
	}

	@Test
	void theWarningStartsAtItsShareOfEitherLimit() {
		assertThat(judge(7, 79_999, null).warning()).isFalse();
		assertThat(judge(8, 0, null).warning()).isTrue();
		assertThat(judge(0, 80_000, null).warning()).isTrue();
		// 80 % of 3 rides is 2.4: the third one, never the second.
		CashLimits three = new CashLimits(3, 100_000);
		assertThat(CashRule.judge(2, 0, three, null, 80, NOW).warning()).isFalse();
		assertThat(CashRule.judge(3, 0, three, null, 80, NOW).warning()).isTrue();
	}

	@Test
	void anOverrideCountsUntilItEndsAndDoesNotHideTheWarning() {
		Verdict during = judge(12, 200_000, NOW.plusNanos(1000));
		assertThat(during.eligible()).isTrue();
		assertThat(during.warning()).isTrue();
		assertThat(during.overrideUntil()).isEqualTo(NOW.plusNanos(1000));
		Verdict after = judge(12, 200_000, NOW);
		assertThat(after.restriction()).isEqualTo(Restriction.BOTH);
		assertThat(after.overrideUntil()).isNull();
	}

	@Test
	void limitsAreAboveZero() {
		assertThatIllegalArgumentException().isThrownBy(() -> new CashLimits(0, 1));
		assertThatIllegalArgumentException().isThrownBy(() -> new CashLimits(1, 0));
	}

}
