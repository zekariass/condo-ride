package com.condoride.api.pricing.domain;

import java.time.Instant;

/**
 * Life cycle of fare tables, distance rules and commission rules: DRAFT → PENDING_APPROVAL → ACTIVE → RETIRED;
 * PENDING_APPROVAL → DRAFT when an approver returns it. An ACTIVE rule may still start later ({@code effectiveFrom}).
 */
public enum RuleStatus {

	DRAFT, PENDING_APPROVAL, ACTIVE, RETIRED;

	/** The status to show at {@code now}: a replaced rule stays ACTIVE until its {@code effectiveTo} is reached. */
	public static RuleStatus at(String stored, Instant effectiveTo, Instant now) {
		RuleStatus status = valueOf(stored);
		return status == ACTIVE && effectiveTo != null && !effectiveTo.isAfter(now) ? RETIRED : status;
	}

}
