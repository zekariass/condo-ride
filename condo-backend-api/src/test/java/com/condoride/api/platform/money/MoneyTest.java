package com.condoride.api.platform.money;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MoneyTest {

	@Test
	void birrAreHundredSantim() {
		assertThat(Money.birr(120)).isEqualTo(Money.etb(12_000));
	}

	@Test
	void addsAndSubtractsInTheSameCurrency() {
		assertThat(Money.birr(80).plus(Money.etb(550))).isEqualTo(Money.etb(8_550));
		assertThat(Money.birr(80).minus(Money.birr(100)).isNegative()).isTrue();
	}

	@Test
	void refusesToMixCurrencies() {
		assertThatThrownBy(() -> Money.birr(1).plus(new Money(100, "USD")))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void rejectsInvalidCurrencyCodes() {
		assertThatThrownBy(() -> new Money(1, "etb")).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void basisPointsRoundHalfAwayFromZero() {
		assertThat(Money.birr(120).basisPoints(1_500)).isEqualTo(Money.birr(18));      // 15 %
		assertThat(Money.etb(1_005).basisPoints(5_000)).isEqualTo(Money.etb(503));     // 502.5 -> 503
		assertThat(Money.etb(1_003).basisPoints(5_000)).isEqualTo(Money.etb(502));     // 501.5 -> 502
		assertThat(Money.etb(1_001).basisPoints(5_000)).isEqualTo(Money.etb(501));     // 500.5 -> 501
		assertThat(Money.etb(999).basisPoints(5_000)).isEqualTo(Money.etb(500));       // 499.5 -> 500
		assertThat(Money.etb(998).basisPoints(5_000)).isEqualTo(Money.etb(499));
		assertThat(Money.etb(-1_005).basisPoints(5_000)).isEqualTo(Money.etb(-503));
	}

	@Test
	void overflowFailsInsteadOfWrapping() {
		assertThatThrownBy(() -> Money.etb(Long.MAX_VALUE).plus(Money.etb(1))).isInstanceOf(ArithmeticException.class);
	}

	@Test
	void serialisesAsApiMoneyObject() {
		String json = JsonMapper.builder().build().writeValueAsString(Money.birr(120));
		assertThat(json).isEqualTo("{\"amountMinor\":12000,\"currency\":\"ETB\"}");
	}

}
