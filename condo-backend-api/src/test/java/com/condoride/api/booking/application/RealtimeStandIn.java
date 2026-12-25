package com.condoride.api.booking.application;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import com.condoride.api.platform.realtime.Realtime;

import org.springframework.context.annotation.Primary;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Instead of the WebSocket: remembers what would be sent, after the commit. For tests that import it. */
@Primary
class RealtimeStandIn implements Realtime {

	record Sent(UUID userId, UserQueue queue, Object payload) {
	}

	private final List<Sent> sent = new CopyOnWriteArrayList<>();

	List<Object> to(UUID userId, UserQueue queue) {
		return sent.stream()
			.filter(message -> message.userId().equals(userId) && message.queue() == queue)
			.map(Sent::payload)
			.toList();
	}

	@Override
	public void toRide(UUID rideId, RideChannel channel, Object payload) {
	}

	@Override
	public void toUser(UUID userId, UserQueue queue, Object payload) {
		Sent message = new Sent(userId, queue, payload);
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			sent.add(message);
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				sent.add(message);
			}
		});
	}

}
