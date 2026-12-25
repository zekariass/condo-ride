package com.condoride.api.driver.domain;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** {@code driver.driver_profiles}. */
public record DriverProfile(UUID userId, String operatorType, DriverStatus status, String firstName, String lastName,
		String licenceGrade, String reviewNote, String suspensionReason, Instant submittedAt, Instant approvedAt) {

	/** First and last name as far as known, or {@code null}. */
	public String fullName() {
		String name = Stream.of(firstName, lastName).filter(part -> part != null).collect(Collectors.joining(" "));
		return name.isEmpty() ? null : name;
	}

}
