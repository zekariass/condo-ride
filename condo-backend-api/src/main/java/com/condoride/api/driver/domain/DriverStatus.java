package com.condoride.api.driver.domain;

import java.util.Set;

/** The verification state machine (technical design §8.6). */
public enum DriverStatus {

	APPLICANT, SUBMITTED, UNDER_REVIEW, CHANGES_REQUESTED, APPROVED, REJECTED, SUSPENDED, DEACTIVATED;

	public boolean canMoveTo(DriverStatus next) {
		if (next == DEACTIVATED) {
			return this != DEACTIVATED;
		}
		return switch (this) {
			case APPLICANT, CHANGES_REQUESTED -> next == SUBMITTED;
			case SUBMITTED -> next == UNDER_REVIEW;
			case UNDER_REVIEW -> next == APPROVED || next == CHANGES_REQUESTED || next == REJECTED;
			case APPROVED -> next == SUSPENDED;
			case SUSPENDED -> next == APPROVED;
			case REJECTED, DEACTIVATED -> false;
		};
	}

	/** Names and licence grade may change only before the application is (re)submitted. */
	public boolean profileEditable() {
		return this == APPLICANT || this == CHANGES_REQUESTED;
	}

	/** Also APPROVED and SUSPENDED, for renewals; not while officers look at the application. */
	public boolean acceptsUploads() {
		return Set.of(APPLICANT, CHANGES_REQUESTED, APPROVED, SUSPENDED).contains(this);
	}

	public boolean documentsReviewable() {
		return Set.of(UNDER_REVIEW, APPROVED, SUSPENDED).contains(this);
	}

}
