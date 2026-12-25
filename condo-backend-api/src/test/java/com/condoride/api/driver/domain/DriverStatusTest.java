package com.condoride.api.driver.domain;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DriverStatusTest {

	@Test
	void onlyTheDocumentedTransitionsExist() {
		Set<String> allowed = new HashSet<>();
		for (DriverStatus from : DriverStatus.values()) {
			for (DriverStatus to : DriverStatus.values()) {
				if (to != DriverStatus.DEACTIVATED && from.canMoveTo(to)) {
					allowed.add(from + ">" + to);
				}
			}
			assertThat(from.canMoveTo(DriverStatus.DEACTIVATED)).isEqualTo(from != DriverStatus.DEACTIVATED);
		}
		assertThat(allowed).containsExactlyInAnyOrder("APPLICANT>SUBMITTED", "CHANGES_REQUESTED>SUBMITTED",
				"SUBMITTED>UNDER_REVIEW", "UNDER_REVIEW>APPROVED", "UNDER_REVIEW>CHANGES_REQUESTED",
				"UNDER_REVIEW>REJECTED", "APPROVED>SUSPENDED", "SUSPENDED>APPROVED");
	}

	@Test
	void documentNumbersAreComparedWithoutPunctuationOrCase() {
		assertThat(DocumentNumbers.canonical(" aa-12 34/5 ")).isEqualTo("AA12345");
		assertThat(DocumentNumbers.canonical("ＡＡ１２３４５")).isEqualTo("AA12345");
		assertThat(DocumentNumbers.problem("--1 2 3")).isNotNull();
		assertThat(DocumentNumbers.problem("1234")).isNull();
		assertThat(DocumentNumbers.problem("1".repeat(41))).isNotNull();
	}

}
