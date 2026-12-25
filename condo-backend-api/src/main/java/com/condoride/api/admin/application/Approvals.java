package com.condoride.api.admin.application;

import java.util.Map;
import java.util.UUID;

/** Changes that need a second person (payments document §11): one asks, somebody else approves, then it happens. */
public interface Approvals {

	/** Takes part in the caller's transaction. @return the id of the open request */
	UUID request(NewRequest request);

	/**
	 * @param payload what the handler needs, as JSON-ready values; ids and amounts, no personal data
	 * @param summary what the approver is shown
	 */
	record NewRequest(String type, String targetType, String targetId, Map<String, Object> payload,
			Map<String, Object> summary, String reason, UUID requestedBy) {
	}

}
