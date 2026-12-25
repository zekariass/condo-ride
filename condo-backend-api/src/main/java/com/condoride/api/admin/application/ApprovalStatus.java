package com.condoride.api.admin.application;

/** {@code EXECUTED}: approved and carried out, which is one step. Everything but {@code PENDING} is final. */
public enum ApprovalStatus {

	PENDING, EXECUTED, REJECTED, WITHDRAWN, EXPIRED

}
