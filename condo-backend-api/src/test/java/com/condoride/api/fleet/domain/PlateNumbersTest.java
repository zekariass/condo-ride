package com.condoride.api.fleet.domain;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class PlateNumbersTest {

	@ParameterizedTest
	@CsvSource({ "a12345,A12345", "' a 12-345 ',A12345", "Ａ１２３４５,A12345", "፩፪፫፬፭,12345", "፲፪,12", "፻,100", "፪፻፭,205",
			"፩፼፳፫፻፵፭,12345", "a፩፪፫,A123", "٣,3", "12\u00a0345,12345" })
	void theSamePlateHasOneSpelling(String typed, String stored) {
		assertThat(PlateNumbers.normalise(typed)).isEqualTo(stored);
	}

	@Test
	void amharicRegionsBecomeTheLatinCode() {
		assertThat(PlateNumbers.normaliseRegion("አ.አ")).isEqualTo("AA");
		assertThat(PlateNumbers.normaliseRegion(" aa")).isEqualTo("AA");
		assertThat(PlateNumbers.normaliseRegion("ቤጉ")).isEqualTo("ቤጉ");
		assertThat(PlateNumbers.searchKey("፫ አአ a12-345")).isEqualTo("3AAA12345");
	}

	@Test
	void onlyPlausiblePartsAreValid() {
		assertThat(PlateNumbers.validCode("3")).isTrue();
		assertThat(PlateNumbers.validCode("")).isFalse();
		assertThat(PlateNumbers.validRegion("A1")).isFalse();
		assertThat(PlateNumbers.validNumber("ABC")).isFalse();
		// Cyrillic А looks like A but is another plate to the unique index.
		assertThat(PlateNumbers.validNumber("А12345")).isFalse();
	}

}
