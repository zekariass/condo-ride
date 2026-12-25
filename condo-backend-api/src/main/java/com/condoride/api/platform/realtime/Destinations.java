package com.condoride.api.platform.realtime;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.condoride.api.platform.realtime.Realtime.RideChannel;
import com.condoride.api.platform.realtime.Realtime.UserQueue;

/**
 * The complete list of destinations. Clients may subscribe to nothing else: the broker would accept wildcards
 * ({@code /topic/rides/*}{@code /location}) and the internal names of other people's queues.
 */
final class Destinations {

	private static final Pattern RIDE = Pattern
		.compile("/topic/rides/([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})/(location|status)");

	private static final Set<String> OWN_QUEUES = Set.of("/user" + queue(UserQueue.BOOKINGS),
			"/user" + queue(UserQueue.EN_ROUTE_REQUESTS));

	private Destinations() {
	}

	static String ride(UUID rideId, RideChannel channel) {
		return "/topic/rides/" + rideId + "/" + channel.name().toLowerCase(Locale.ROOT);
	}

	/** Without the {@code /user} prefix. */
	static String queue(UserQueue queue) {
		return "/queue/" + queue.name().toLowerCase(Locale.ROOT).replace('_', '-');
	}

	static boolean isOwnQueue(String destination) {
		return destination != null && OWN_QUEUES.contains(destination);
	}

	static Optional<RideTopic> rideTopic(String destination) {
		Matcher matcher = destination == null ? null : RIDE.matcher(destination);
		return matcher == null || !matcher.matches() ? Optional.empty()
				: Optional.of(new RideTopic(UUID.fromString(matcher.group(1)),
						RideChannel.valueOf(matcher.group(2).toUpperCase(Locale.ROOT))));
	}

	record RideTopic(UUID rideId, RideChannel channel) {
	}

}
