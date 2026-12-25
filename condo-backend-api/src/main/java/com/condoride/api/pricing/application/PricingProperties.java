package com.condoride.api.pricing.application;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param quoteTtl how long a passenger may book at a quoted price */
@Validated
@ConfigurationProperties("condoride.pricing")
public record PricingProperties(@NotNull Duration quoteTtl) {
}
