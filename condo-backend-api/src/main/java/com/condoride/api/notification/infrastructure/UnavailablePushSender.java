package com.condoride.api.notification.infrastructure;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import com.condoride.api.notification.application.PushSender;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Default: no push goes out. Messages stay in the inbox, and critical ones fall back to SMS. */
@Component
@ConditionalOnProperty(name = DevPushInbox.PROVIDER_PROPERTY, havingValue = "none", matchIfMissing = true)
class UnavailablePushSender implements PushSender {

	@Override
	public List<Result> send(List<Push> batch) {
		return batch.stream().map(push -> Result.rejected("NOT_CONFIGURED")).toList();
	}

	@Override
	public Map<String, Result> receipts(Collection<String> refs) {
		return Map.of();
	}

}
