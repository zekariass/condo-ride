package com.condoride.api.platform.realtime;

import java.nio.charset.StandardCharsets;

import com.condoride.api.platform.realtime.ClientFrames.Refused;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.Message;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.messaging.StompSubProtocolErrorHandler;

/** STOMP over WebSocket at {@code /ws} (API specification §3.12), with an in-memory broker on every instance. */
@Configuration(proxyBeanMethods = false)
@EnableWebSocketMessageBroker
class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

	private static final Logger log = LoggerFactory.getLogger(WebSocketConfig.class);

	private static final long HEARTBEAT_MS = 20_000;

	private static final int MAX_FRAME_BYTES = 8 * 1024;

	private static final int MAX_BUFFERED_BYTES = 128 * 1024;

	private static final int SEND_TIMEOUT_MS = 10_000;

	private final RealtimeProperties properties;

	private final ClientFrames clientFrames;

	private final PositionFrames positionFrames;

	private final RealtimeSessions sessions;

	private final TaskScheduler scheduler;

	WebSocketConfig(RealtimeProperties properties, ClientFrames clientFrames, PositionFrames positionFrames,
			RealtimeSessions sessions, @Lazy @Qualifier("messageBrokerTaskScheduler") TaskScheduler scheduler) {
		this.properties = properties;
		this.clientFrames = clientFrames;
		this.positionFrames = positionFrames;
		this.sessions = sessions;
		this.scheduler = scheduler;
	}

	@Override
	public void registerStompEndpoints(StompEndpointRegistry registry) {
		// Without an entry here browsers may only connect from the API's own origin. A request without an Origin passes.
		registry.addEndpoint("/ws").setAllowedOrigins(properties.allowedOrigins().toArray(String[]::new));
		registry.setErrorHandler(new CodeOnlyErrors(sessions));
	}

	@Override
	public void configureMessageBroker(MessageBrokerRegistry registry) {
		registry.enableSimpleBroker("/topic", "/queue")
			.setHeartbeatValue(new long[] { HEARTBEAT_MS, HEARTBEAT_MS })
			.setTaskScheduler(scheduler);
		registry.setPreservePublishOrder(true);
	}

	@Override
	public void configureClientInboundChannel(ChannelRegistration registration) {
		registration.interceptors(clientFrames);
	}

	@Override
	public void configureClientOutboundChannel(ChannelRegistration registration) {
		registration.interceptors(positionFrames);
	}

	@Override
	public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
		registration.setMessageSizeLimit(MAX_FRAME_BYTES)
			.setSendBufferSizeLimit(MAX_BUFFERED_BYTES)
			.setSendTimeLimit(SEND_TIMEOUT_MS)
			.setTimeToFirstMessage((int) properties.connectTimeout().toMillis())
			.addDecoratorFactory(sessions::track);
	}

	/** The ERROR frame says a code and nothing about the inside. The connection is closed after it, with that code. */
	private static final class CodeOnlyErrors extends StompSubProtocolErrorHandler {

		private final RealtimeSessions sessions;

		private CodeOnlyErrors(RealtimeSessions sessions) {
			this.sessions = sessions;
		}

		@Override
		public Message<byte[]> handleClientMessageProcessingError(Message<byte[]> clientMessage, Throwable ex) {
			ErrorCode known = known(clientMessage, ex);
			if (known == ErrorCode.INTERNAL_ERROR) {
				log.error("A WebSocket frame could not be handled", ex);
			}
			sessions.refuse(known);
			String code = known.name();
			StompHeaderAccessor error = StompHeaderAccessor.create(StompCommand.ERROR);
			error.setMessage(code);
			error.setLeaveMutable(true);
			return MessageBuilder.createMessage(code.getBytes(StandardCharsets.UTF_8), error.getMessageHeaders());
		}

		private static ErrorCode known(Message<byte[]> clientMessage, Throwable ex) {
			if (clientMessage == null) {
				// It could not even be read as a frame.
				return ErrorCode.MALFORMED_REQUEST;
			}
			// What the framework refuses itself, unwrapped: any frame before CONNECT, and a second CONNECT.
			if (ex instanceof IllegalStateException) {
				StompCommand command = StompHeaderAccessor.wrap(clientMessage).getCommand();
				return command == StompCommand.CONNECT || command == StompCommand.STOMP ? ErrorCode.FORBIDDEN
						: ErrorCode.UNAUTHENTICATED;
			}
			for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
				if (cause instanceof Refused refused) {
					return refused.code();
				}
			}
			return ErrorCode.INTERNAL_ERROR;
		}

	}

}
