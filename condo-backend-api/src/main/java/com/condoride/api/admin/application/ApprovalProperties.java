package com.condoride.api.admin.application;

import java.time.Duration;

import jakarta.validation.constraints.NotNull;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * {@code condoride.approvals.*}.
 *
 * @param openFor after this a request that nobody decided is given up
 */
@Validated
@ConfigurationProperties("condoride.approvals")
public record ApprovalProperties(@NotNull Duration openFor) {
}
