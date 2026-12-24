package com.condoride.api.platform;

import java.util.List;

import com.condoride.api.platform.logging.Redact;
import com.condoride.api.platform.web.paging.Cursors;
import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PlatformUtilitiesTest {

	@Test
	void phoneNumbersAreMasked() {
		assertThat(Redact.phone("+251911234567")).isEqualTo("+2519******67");
		assertThat(Redact.phone("0911234567")).isEqualTo("09******67");
		assertThat(Redact.phone(null)).isEmpty();
	}

	@Test
	void accountNumbersKeepOnlyTheLastFour() {
		assertThat(Redact.lastFour("1000123456789")).isEqualTo("*********6789");
		assertThat(Redact.lastFour("123")).isEqualTo("***");
	}

	@Test
	void cursorsRoundTrip() {
		String cursor = Cursors.encode("2026-12-08T04:30:00Z", "0194f1c2-0000-7000-8000-000000000001");
		assertThat(Cursors.decode(cursor, 2))
			.isEqualTo(List.of("2026-12-08T04:30:00Z", "0194f1c2-0000-7000-8000-000000000001"));
	}

	@Test
	void tamperedCursorsAreRejectedAsValidationErrors() {
		assertThatThrownBy(() -> Cursors.decode("not base64!", 2)).isInstanceOfSatisfying(ApiException.class,
				ex -> assertThat(ex.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
		assertThatThrownBy(() -> Cursors.decode(Cursors.encode("only-one"), 2)).isInstanceOf(ApiException.class);
	}

	@Test
	void pageSizesAreClamped() {
		assertThat(Cursors.limit(null)).isEqualTo(20);
		assertThat(Cursors.limit(0)).isEqualTo(1);
		assertThat(Cursors.limit(10_000)).isEqualTo(100);
	}

	@Test
	void problemTypesAreStableUrls() {
		assertThat(ErrorCode.SEATS_UNAVAILABLE.type())
			.hasToString("https://api.condoride.et/problems/seats-unavailable");
	}

}
