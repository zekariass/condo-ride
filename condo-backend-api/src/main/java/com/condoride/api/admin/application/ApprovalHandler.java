package com.condoride.api.admin.application;

import java.util.Map;
import java.util.UUID;

/** Carries out one type of approved change. A bean per type; the module that owns the change implements it. */
public interface ApprovalHandler {

	String type();

	/**
	 * Inside the transaction of the approval. An {@code ApiException} leaves the request open and is shown to the
	 * approver.
	 */
	void execute(Approved request);

	record Approved(UUID id, String targetId, Map<String, Object> payload, String reason, UUID requestedBy,
			UUID approvedBy) {
	}

}
