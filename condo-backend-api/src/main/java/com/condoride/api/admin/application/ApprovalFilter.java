package com.condoride.api.admin.application;

/** Which requests to list: those with one status, or {@code DECIDED} for all that are not open any more. */
public enum ApprovalFilter {

	PENDING, EXECUTED, REJECTED, WITHDRAWN, EXPIRED, DECIDED

}
