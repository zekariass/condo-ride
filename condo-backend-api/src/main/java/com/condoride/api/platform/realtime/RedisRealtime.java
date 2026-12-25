package com.condoride.api.platform.realtime;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.MimeTypeUtils;

/**
 * Sends through Redis pub/sub, because the phone may be connected to another instance: every instance, this one
 * included, passes what it receives on to its own connections.
 *
 * <p>One thread sends, in order, from a bounded queue. A slow or missing Redis therefore costs messages, never the
 * time of a request; phones read the same from the REST API.
 */
@Component
class RedisRealtime implements Realtime, MessageListener {

	static final String CHANNEL = "realtime";

	private static final Logger log = LoggerFactory.getLogger(RedisRealtime.class);

	private static final int MAX_WAITING = 5_000;

	private final StringRedisTemplate redis;

	private final SimpMessagingTemplate connections;

	private final JsonMapper json;

	private final ThreadPoolExecutor sender = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
			new ArrayBlockingQueue<>(MAX_WAITING), Thread.ofPlatform().name("realtime-sender").daemon().factory());

	RedisRealtime(StringRedisTemplate redis, SimpMessagingTemplate connections, JsonMapper json) {
		this.redis = redis;
		this.connections = connections;
		this.json = json;
	}

	@Override
	public void toRide(UUID rideId, RideChannel channel, Object payload) {
		afterCommit(null, Destinations.ride(rideId, channel), payload);
	}

	@Override
	public void toUser(UUID userId, UserQueue queue, Object payload) {
		afterCommit(userId, Destinations.queue(queue), payload);
	}

	private void afterCommit(UUID userId, String destination, Object payload) {
		String envelope;
		try {
			envelope = json.writeValueAsString(new Envelope(userId, destination, json.writeValueAsString(payload)));
		}
		catch (RuntimeException ex) {
			log.error("Realtime message for {} cannot be written: {}", kind(destination), ex.getClass().getSimpleName());
			return;
		}
		if (!TransactionSynchronizationManager.isSynchronizationActive()) {
			enqueue(envelope);
			return;
		}
		TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
			@Override
			public void afterCommit() {
				enqueue(envelope);
			}
		});
	}

	private void enqueue(String envelope) {
		try {
			sender.execute(() -> publish(envelope));
		}
		catch (RejectedExecutionException ex) {
			log.warn("Realtime message dropped: {} are waiting", sender.getQueue().size());
		}
	}

	private void publish(String envelope) {
		try {
			redis.convertAndSend(CHANNEL, envelope);
		}
		catch (RuntimeException ex) {
			log.warn("Realtime message lost: Redis failed ({})", ex.getClass().getSimpleName());
		}
	}

	/** From Redis to the connections of this instance. */
	@Override
	public void onMessage(Message message, byte[] pattern) {
		try {
			Envelope envelope = json.readValue(message.getBody(), Envelope.class);
			// Not convertAndSend: that calls bytes an octet stream, which reaches the phone as a binary frame.
			SimpMessageHeaderAccessor headers = SimpMessageHeaderAccessor.create(SimpMessageType.MESSAGE);
			headers.setContentType(MimeTypeUtils.APPLICATION_JSON);
			connections.send(
					envelope.userId() == null ? envelope.destination()
							: "/user/" + envelope.userId() + envelope.destination(),
					MessageBuilder.createMessage(envelope.payload().getBytes(StandardCharsets.UTF_8),
							headers.getMessageHeaders()));
		}
		catch (RuntimeException ex) {
			log.warn("Realtime message could not be delivered ({})", ex.getClass().getSimpleName());
		}
	}

	private static String kind(String destination) {
		return destination.startsWith("/topic/") ? "a ride" : destination;
	}

	@PreDestroy
	void stop() {
		sender.shutdown();
	}

	/**
	 * @param userId {@code null} for a topic
	 * @param payload JSON, passed on as it is
	 */
	record Envelope(UUID userId, String destination, String payload) {
	}

}
