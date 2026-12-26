package com.condoride.api.demand.application;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.condoride.api.notification.application.Notice;
import com.condoride.api.notification.application.NoticeType;
import com.condoride.api.notification.application.Notifier;

import org.springframework.context.annotation.Primary;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Instead of the real one, for tests that import it: keeps what was sent by transactions that committed. */
@Primary
class RecordingNotifier implements Notifier {

	private final List<Notice> sent = new CopyOnWriteArrayList<>();

	private final Set<UUID> failing = ConcurrentHashMap.newKeySet();

	@Override
	public void send(Notice notice) {
		if (!TransactionSynchronizationManager.isActualTransactionActive()) {
			throw new IllegalStateException("needs a transaction");
		}
		if (failing.contains(notice.userId())) {
			throw new IllegalStateException("as the test wants it");
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				sent.add(notice);
			}
		});
	}

	/** Only the messages of route alerts: other modules send theirs here too. */
	List<Notice> to(UUID userId) {
		return sent.stream()
			.filter(notice -> notice.type() == NoticeType.ROUTE_ALERT_MATCHED && notice.userId().equals(userId))
			.toList();
	}

	void failFor(UUID userId, boolean fails) {
		if (fails) {
			failing.add(userId);
		}
		else {
			failing.remove(userId);
		}
	}

}
