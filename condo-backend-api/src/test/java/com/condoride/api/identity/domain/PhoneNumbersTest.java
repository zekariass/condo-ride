package com.condoride.api.identity.domain;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class PhoneNumbersTest {

	@ParameterizedTest
	@ValueSource(strings = { "0911234567", "0911 234 567", "911234567", "+251911234567", "+251 91 123 4567",
			"251911234567", "00251911234567", "(0911) 234-567" })
	void acceptsTheWaysPeopleTypeAnEthioTelecomNumber(String input) {
		assertThat(PhoneNumbers.normalise(input)).contains("+251911234567");
	}

	@ParameterizedTest
	@ValueSource(strings = { "0711234567", "+251711234567" })
	void acceptsSafaricomNumbers(String input) {
		assertThat(PhoneNumbers.normalise(input)).contains("+251711234567");
	}

	@ParameterizedTest
	@ValueSource(strings = { "0111234567", "091123456", "09112345678", "+254711234567", "abc", "", "+251 81 123 4567" })
	void rejectsLandlinesForeignAndMalformedNumbers(String input) {
		assertThat(PhoneNumbers.normalise(input)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { " " })
	void rejectsBlank(String input) {
		assertThat(PhoneNumbers.normalise(input)).isEmpty();
	}

}
