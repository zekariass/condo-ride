package com.condoride.api.platform.realtime;

import com.condoride.api.platform.realtime.Destinations.RideTopic;
import com.condoride.api.platform.realtime.Realtime.RideChannel;

import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessageType;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

/** Keeps positions from subscribers who may no longer follow the ride, for example after they cancelled. */
@Component
class PositionFrames implements ChannelInterceptor {

	private final RealtimeSessions sessions;

	PositionFrames(RealtimeSessions sessions) {
		this.sessions = sessions;
	}

	@Override
	public Message<?> preSend(Message<?> message, MessageChannel channel) {
		if (SimpMessageHeaderAccessor.getMessageType(message.getHeaders()) != SimpMessageType.MESSAGE) {
			return message;
		}
		RideTopic topic = Destinations.rideTopic(SimpMessageHeaderAccessor.getDestination(message.getHeaders()))
			.orElse(null);
		return topic == null || topic.channel() != RideChannel.LOCATION
				|| sessions.maySeePosition(SimpMessageHeaderAccessor.getSessionId(message.getHeaders()), topic.rideId())
						? message : null;
	}

}
