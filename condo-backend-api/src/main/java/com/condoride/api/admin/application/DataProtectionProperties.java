package com.condoride.api.admin.application;

import java.time.Duration;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * Deadlines of the data-protection records ({@code condoride.data-protection}).
 *
 * @param answerWithinDays a person's request about their data
 * @param tellWithin the authority and the people, once a breach is known
 */
@Validated
@ConfigurationProperties("condoride.data-protection")
public record DataProtectionProperties(@Min(1) @Max(365) int answerWithinDays, @NotNull Duration tellWithin) {

}
