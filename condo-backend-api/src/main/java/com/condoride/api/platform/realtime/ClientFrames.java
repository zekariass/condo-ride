package com.condoride.api.platform.realtime;

import java.util.UUID;

import com.condoride.api.platform.security.UserTokens;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Every frame a client sends passes here first. Only signing in, subscribing to a known destination, unsubscribing and
 * saying goodbye are possible; anything else ends the connection. Clients never send messages: they use the REST API.
 */
@Component
class ClientFrames implements ChannelInterceptor {

	private static final String BEARER = "Bearer ";

	private final UserTokens tokens;

	private final RealtimeSessions sessions;

	private final RideTopicAccess access;

	ClientFrames(UserTokens tokens, RealtimeSessions sessions, @Lazy RideTopicAccess access) {
		this.tokens = tokens;
		this.sessions = sessions;
		this.access = access;
	}

	@Override
	public Message<?> preSend(Message<?> message, MessageChannel channel) {
		StompHeaderAccessor frame = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
		if (frame == null) {
			throw new Refused(ErrorCode.FORBIDDEN);
		}
		if (frame.getMessageType() == SimpMessageType.HEARTBEAT) {
			return message;
		}
		StompCommand command = frame.getCommand();
		switch (command) {
			case CONNECT, STOMP -> connect(frame);
			case SUBSCRIBE -> subscribe(frame);
			case UNSUBSCRIBE, DISCONNECT -> {
			}
			case null, default -> throw new Refused(ErrorCode.FORBIDDEN);
		}
		return message;
	}

	private void connect(StompHeaderAccessor frame) {
		String header = frame.getFirstNativeHeader("Authorization");
		Jwt token = header == null || !header.startsWith(BEARER) ? null
				: tokens.verify(header.substring(BEARER.length()).strip()).orElse(null);
		if (token == null) {
			throw new Refused(ErrorCode.UNAUTHENTICATED);
		}
		if (!sessions.signIn(frame.getSessionId(), UUID.fromString(token.getSubject()), token.getExpiresAt())) {
			throw new Refused(ErrorCode.FORBIDDEN);
		}
		String userId = UUID.fromString(token.getSubject()).toString();
		frame.setUser(() -> userId);
	}

	private void subscribe(StompHeaderAccessor frame) {
		if (frame.getUser() == null) {
			throw new Refused(ErrorCode.UNAUTHENTICATED);
		}
		String destination = frame.getDestination();
		if (Destinations.isOwnQueue(destination)) {
			return;
		}
		UUID userId = UUID.fromString(frame.getUser().getName());
		Destinations.rideTopic(destination)
			.filter(topic -> access.mayFollow(topic.rideId(), userId))
			.orElseThrow(() -> new Refused(ErrorCode.FORBIDDEN));
	}

	/** Its message is an error code, the only thing the client is told. */
	static final class Refused extends MessagingException {

		private final ErrorCode code;

		Refused(ErrorCode code) {
			super(code.name());
			this.code = code;
		}

		ErrorCode code() {
			return code;
		}

	}

}
