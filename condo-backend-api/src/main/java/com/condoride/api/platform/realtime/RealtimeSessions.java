package com.condoride.api.platform.realtime;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

/** The open connections of this instance: who they belong to, until when, and which vehicles they may see. */
@Component
class RealtimeSessions {

	/** Tells the app to get a new token and connect again. */
	static final CloseStatus TOKEN_EXPIRED = new CloseStatus(4401, "TOKEN_EXPIRED");

	private static final Logger log = LoggerFactory.getLogger(RealtimeSessions.class);

	private final Map<String, Connection> connections = new ConcurrentHashMap<>();

	private final RideTopicAccess access;

	private final RealtimeProperties properties;

	private final TaskScheduler scheduler;

	private final Clock clock;

	RealtimeSessions(@Lazy RideTopicAccess access, RealtimeProperties properties,
			@Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler scheduler, Clock clock) {
		this.access = access;
		this.properties = properties;
		this.scheduler = scheduler;
		this.clock = clock;
	}

	/** Registers every connection while it is open. */
	WebSocketHandler track(WebSocketHandler handler) {
		return new WebSocketHandlerDecorator(handler) {
			@Override
			public void afterConnectionEstablished(WebSocketSession session) throws Exception {
				connections.put(session.getId(), new Connection(session));
				super.afterConnectionEstablished(session);
			}

			@Override
			public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
				Connection closed = connections.remove(session.getId());
				if (closed != null) {
					closed.end();
				}
				super.afterConnectionClosed(session, status);
			}
		};
	}

	/**
	 * Binds a connection to its user, once, and closes it when the token expires.
	 *
	 * @return {@code false} when it is closed already or belongs to somebody
	 */
	boolean signIn(String sessionId, UUID userId, Instant expiresAt) {
		Connection connection = connections.get(sessionId);
		if (connection == null || !connection.signIn(userId)) {
			return false;
		}
		connection.expiry = scheduler.schedule(() -> connection.close(TOKEN_EXPIRED), expiresAt);
		return true;
	}

	/**
	 * Whether the connection may still see where the ride is. A subscription can outlive the booking behind it, so
	 * this is asked for every position; the answer is remembered for a moment.
	 */
	boolean maySeePosition(String sessionId, UUID rideId) {
		Connection connection = connections.get(sessionId);
		if (connection == null || connection.userId == null) {
			return false;
		}
		Instant now = clock.instant();
		Decision known = connection.decisions.get(rideId);
		if (known == null || known.until().isBefore(now)) {
			known = new Decision(access.mayFollow(rideId, connection.userId), now.plus(properties.accessRecheck()));
			connection.decisions.put(rideId, known);
		}
		return known.allowed();
	}

	private record Decision(boolean allowed, Instant until) {
	}

	private static final class Connection {

		private final WebSocketSession session;

		private final Map<UUID, Decision> decisions = new ConcurrentHashMap<>();

		private volatile UUID userId;

		private volatile ScheduledFuture<?> expiry;

		private Connection(WebSocketSession session) {
			this.session = session;
		}

		private synchronized boolean signIn(UUID user) {
			if (userId != null) {
				return false;
			}
			userId = user;
			return true;
		}

		private void end() {
			if (expiry != null) {
				expiry.cancel(false);
			}
		}

		private void close(CloseStatus status) {
			try {
				session.close(status);
			}
			catch (IOException | RuntimeException ex) {
				log.debug("Could not close a WebSocket connection: {}", ex.getClass().getSimpleName());
			}
		}

	}

}
