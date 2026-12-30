package com.condoride.api.ride.application;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import com.condoride.api.StaffTokens;
import com.condoride.api.platform.realtime.Realtime;
import com.condoride.api.platform.realtime.Realtime.RideChannel;
import com.condoride.api.platform.realtime.Realtime.UserQueue;
import com.condoride.api.platform.security.AuthProperties;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The WebSocket with a real connection and hand-written STOMP frames (API specification §3.12): who may listen to what,
 * and that nobody can say anything.
 */
class RealtimeTests extends RunningRideTest {

	@LocalServerPort
	int port;

	@Autowired
	Realtime realtime;

	@Autowired
	StringRedisTemplate redis;

	@Autowired
	JwtEncoder encoder;

	@Autowired
	AuthProperties auth;

	@Autowired
	ApplicationContext context;

	@Test
	void aPassengerFollowsTheRide() throws Exception {
		UUID ride = started(600);
		UUID passenger = follower(ride);
		try (Phone phone = connected(passenger)) {
			phone.subscribe("/topic/rides/" + ride + "/location");
			phone.subscribe("/topic/rides/" + ride + "/status");
			phone.settle();
			reported(ride, point(3500, Instant.now()));

			// The stop is passed first, then the position is sent.
			String passed = phone.message();
			assertThat(passed).contains("destination:/topic/rides/" + ride + "/status", "application/json");
			assertThat(JsonPath.<Map<String, Object>>read(json(passed), "$")).containsEntry("rideId", ride.toString())
				.containsEntry("status", "IN_PROGRESS")
				.containsEntry("stopSeq", 1)
				.containsKey("at");
			String location = phone.message();
			assertThat(location).contains("destination:/topic/rides/" + ride + "/location");
			assertThat(JsonPath.<Map<String, Object>>read(json(location), "$")).containsOnlyKeys("lat", "lng", "recordedAt");

			tx.executeWithoutResult(status -> runs.complete(ride, driver.id(), Instant.now()));
			assertThat(json(phone.message())).contains("COMPLETED").doesNotContain("stopSeq");
		}
	}

	@Test
	void aStrangerCannotFollowARide() throws Exception {
		UUID ride = started(60);
		for (String destination : List.of("/topic/rides/" + ride + "/location", "/topic/rides/" + ride + "/status")) {
			try (Phone phone = connected(UUID.randomUUID())) {
				phone.subscribe(destination);
				phone.refused("FORBIDDEN");
			}
		}
	}

	@Test
	void wildcardsAndInternalNamesAreRefusedEvenForAPassenger() throws Exception {
		UUID ride = started(60);
		UUID passenger = follower(ride);
		UUID other = UUID.randomUUID();
		for (String destination : List.of("/topic/rides/*/location", "/topic/**", "/topic/rides/" + ride + "/*",
				"/topic/rides/{id}/location", "/topic/rides/" + ride + "/location/", "/queue/bookings",
				"/queue/**", "/user/" + other + "/queue/bookings", "/user/queue/**", "/user/queue/other",
				"/topic/rides/" + ride + "/location?x", "/app/anything")) {
			try (Phone phone = connected(passenger)) {
				phone.subscribe(destination);
				phone.refused("FORBIDDEN");
			}
		}
	}

	@Test
	void aConnectionNeedsAValidTokenOfThisApp() throws Exception {
		UUID user = UUID.randomUUID();
		String staff = new StaffTokens(db, tokens).staffToken("PLATFORM_ADMIN");
		String valid = token(user);
		for (String header : List.of("", "Authorization:\n", "Authorization:" + valid + "\n",
				"Authorization:Bearer nonsense\n", "Authorization:" + staff + "\n",
				"Authorization:Bearer " + expiring(user, Instant.now().minusSeconds(1)) + "\n",
				"Authorization:Bearer " + valid.substring(0, valid.length() - 6) + "AAAAAA\n")) {
			try (Phone phone = new Phone()) {
				phone.send("CONNECT\naccept-version:1.2\nhost:x\n" + header + "\n");
				phone.refused("UNAUTHENTICATED");
			}
		}
		// Not in the address either.
		try (Phone phone = new Phone("?access_token=" + valid + "&token=" + valid, null)) {
			phone.send("CONNECT\naccept-version:1.2\nhost:x\n\n");
			phone.refused("UNAUTHENTICATED");
		}
	}

	@Test
	void nothingHappensBeforeSigningInAndNobodySignsInTwice() throws Exception {
		try (Phone phone = new Phone()) {
			phone.subscribe("/user/queue/bookings");
			phone.refused("UNAUTHENTICATED");
		}
		try (Phone phone = connected(UUID.randomUUID())) {
			phone.connect(token(UUID.randomUUID()));
			phone.refused("FORBIDDEN");
		}
		try (Phone phone = new Phone()) {
			phone.send("NONSENSE\n\n");
			phone.refused("MALFORMED_REQUEST");
		}
	}

	@Test
	void clientsCannotSend() throws Exception {
		UUID ride = started(60);
		UUID passenger = follower(ride);
		try (Phone listener = connected(passenger)) {
			listener.subscribe("/topic/rides/" + ride + "/location");
			listener.subscribe("/user/queue/bookings");
			listener.settle();
			for (String destination : List.of("/topic/rides/" + ride + "/location", "/user/" + passenger + "/queue/bookings",
					"/queue/bookings", "/app/x")) {
				try (Phone phone = connected(passenger)) {
					phone.send("SEND\ndestination:" + destination + "\n\n{\"lat\":1}");
					phone.refused("FORBIDDEN");
				}
			}
			for (String command : List.of("MESSAGE\ndestination:/topic/rides/" + ride + "/location\n", "BEGIN\ntransaction:1\n")) {
				try (Phone phone = connected(passenger)) {
					phone.send(command + "\n");
					phone.ended();
				}
			}
			assertThat(listener.next(500)).isNull();
		}
	}

	@Test
	void aQueueBelongsToOnePerson() throws Exception {
		UUID one = UUID.randomUUID();
		UUID other = UUID.randomUUID();
		try (Phone mine = connected(one); Phone second = connected(one); Phone theirs = connected(other)) {
			for (Phone phone : List.of(mine, second, theirs)) {
				phone.subscribe("/user/queue/bookings");
				phone.subscribe("/user/queue/en-route-requests");
				phone.settle();
			}
			realtime.toUser(one, UserQueue.BOOKINGS, Map.of("bookingId", "b1"));
			assertThat(mine.message()).contains("destination:/user/queue/bookings", "\"b1\"");
			assertThat(second.message()).contains("\"b1\"");
			realtime.toUser(other, UserQueue.EN_ROUTE_REQUESTS, Map.of("bookingId", "b2"));
			assertThat(theirs.message()).contains("destination:/user/queue/en-route-requests", "\"b2\"");
			assertThat(mine.next(300)).isNull();
		}
	}

	@Test
	void positionsStopWhenThePassengerMayNoLongerFollow() throws Exception {
		UUID ride = started(600);
		UUID passenger = follower(ride);
		try (Phone phone = connected(passenger)) {
			phone.subscribe("/topic/rides/" + ride + "/location");
			phone.subscribe("/topic/rides/" + ride + "/status");
			phone.settle();
			// Cancelled between subscribing and the first position.
			when(passengers.mayFollow(ride, passenger)).thenReturn(false);
			realtime.toRide(ride, RideChannel.LOCATION, Map.of("lat", 9.0));
			realtime.toRide(ride, RideChannel.STATUS, Map.of("status", "IN_PROGRESS"));
			// The first thing that arrives was sent after the position.
			assertThat(phone.message()).contains("/status");
			assertThat(phone.next(300)).isNull();
		}
	}

	@Test
	void theConnectionEndsWithItsToken() throws Exception {
		try (Phone phone = new Phone()) {
			phone.connect(expiring(UUID.randomUUID(), Instant.now().plusSeconds(3)));
			assertThat(phone.next(2000)).startsWith("CONNECTED");
			assertThat(phone.closed.get(10, TimeUnit.SECONDS)).isEqualTo(4401);
		}
	}

	@Test
	void messagesFollowTheTransaction() throws Exception {
		UUID user = UUID.randomUUID();
		try (Phone phone = connected(user)) {
			phone.subscribe("/user/queue/bookings");
			phone.settle();
			tx.executeWithoutResult(status -> {
				realtime.toUser(user, UserQueue.BOOKINGS, Map.of("n", 1));
				status.setRollbackOnly();
			});
			tx.executeWithoutResult(status -> {
				realtime.toUser(user, UserQueue.BOOKINGS, Map.of("n", 2));
				assertThat(phone.next(300)).isNull();
			});
			assertThat(json(phone.message())).isEqualTo("{\"n\":2}");
			for (int i = 3; i < 40; i++) {
				realtime.toUser(user, UserQueue.BOOKINGS, Map.of("n", i));
			}
			for (int i = 3; i < 40; i++) {
				assertThat(json(phone.message())).isEqualTo("{\"n\":" + i + "}");
			}
		}
	}

	/** What another instance publishes reaches the phones of this one. */
	@Test
	void messagesOfOtherInstancesArrive() throws Exception {
		UUID user = UUID.randomUUID();
		try (Phone phone = connected(user)) {
			phone.subscribe("/user/queue/bookings");
			phone.settle();
			redis.convertAndSend("realtime", "not json");
			redis.convertAndSend("realtime",
					"{\"userId\":\"" + user + "\",\"destination\":\"/queue/bookings\",\"payload\":\"{\\\"n\\\":7}\"}");
			assertThat(json(phone.message())).isEqualTo("{\"n\":7}");
		}
	}

	@Test
	void otherWebsitesCannotConnect() throws Exception {
		new Phone("", "http://localhost:" + port).close();
		assertThatThrownBy(() -> new Phone("", "https://evil.example")).isInstanceOf(CompletionException.class)
			.hasCauseInstanceOf(WebSocketHandshakeException.class);
	}

	/** The channels' executors must not replace the one that delivers the outbox events. */
	@Test
	void theApplicationKeepsItsOwnExecutor() {
		assertThat(context.containsBean("applicationTaskExecutor")).isTrue();
	}

	private UUID follower(UUID ride) {
		UUID passenger = UUID.randomUUID();
		when(passengers.mayFollow(ride, passenger)).thenReturn(true);
		return passenger;
	}

	private String expiring(UUID user, Instant at) {
		return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.ES256).build(),
				JwtClaimsSet.builder()
					.issuer(auth.issuer())
					.subject(user.toString())
					.audience(List.of(AuthProperties.USER_AUDIENCE))
					.issuedAt(at.minusSeconds(900))
					.expiresAt(at)
					.claim("roles", List.of("PASSENGER"))
					.build())).getTokenValue();
	}

	private Phone connected(UUID user) throws Exception {
		Phone phone = new Phone();
		phone.connect(token(user));
		assertThat(phone.next(10_000)).startsWith("CONNECTED");
		return phone;
	}

	private static String json(String frame) {
		return frame.substring(frame.indexOf("\n\n") + 2);
	}

	/** What the client reports when a connection ends without a close frame. */
	private static final int CUT_OFF = 1006;

	private int cutOff;

	private final class Phone implements WebSocket.Listener, AutoCloseable {

		private final LinkedBlockingQueue<String> frames = new LinkedBlockingQueue<>();

		private final CompletableFuture<Integer> closed = new CompletableFuture<>();

		private final StringBuilder partial = new StringBuilder();

		private volatile String reason;

		private final HttpClient http = HttpClient.newHttpClient();

		private final WebSocket socket;

		private int subscriptions;

		Phone() {
			this("", null);
		}

		Phone(String query, String origin) {
			WebSocket.Builder builder = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
			if (origin != null) {
				builder.header("Origin", origin);
			}
			this.socket = builder.buildAsync(URI.create("ws://localhost:" + port + "/ws" + query), this).join();
		}

		void send(String frame) {
			socket.sendText(frame + "\0", true).join();
		}

		void connect(String token) {
			send("CONNECT\naccept-version:1.2\nheart-beat:0,0\nhost:x\nAuthorization:Bearer " + token + "\n\n");
		}

		void subscribe(String destination) {
			send("SUBSCRIBE\nid:s" + subscriptions++ + "\ndestination:" + destination + "\n\n");
		}

		/** The simple broker sends no receipts, so give it a moment to register the subscriptions. */
		void settle() throws InterruptedException {
			Thread.sleep(300);
			assertThat(frames).isEmpty();
		}

		String next(long millis) {
			try {
				return frames.poll(millis, TimeUnit.MILLISECONDS);
			}
			catch (InterruptedException ex) {
				throw new IllegalStateException(ex);
			}
		}

		String message() {
			String frame = next(10_000);
			assertThat(frame).isNotNull().startsWith("MESSAGE");
			return frame;
		}

		/**
		 * The connection is closed with the code as its reason. The ERROR frame before it, with nothing but the code, can
		 * be lost when the server is still busy sending. Very rarely the closing itself cannot be sent then, and Tomcat cuts
		 * the connection (1006, no reason): refused all the same, but accepted only once in a test.
		 */
		void refused(String code) throws Exception {
			ended();
			if (closed.get() == CUT_OFF) {
				assertThat(++cutOff).as("connections closed without a reason").isEqualTo(1);
			}
			else {
				assertThat(reason).isEqualTo(code);
			}
			String frame = frames.poll();
			if (frame != null) {
				assertThat(frame).startsWith("ERROR").contains("message:" + code).endsWith(code);
			}
			assertThat(frames).isEmpty();
		}

		void ended() throws Exception {
			closed.get(10, TimeUnit.SECONDS);
		}

		@Override
		public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
			partial.append(data);
			if (last) {
				String frame = partial.toString().replace("\0", "").stripLeading();
				partial.setLength(0);
				if (!frame.isBlank()) {
					frames.add(frame);
				}
			}
			webSocket.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
			this.reason = reason;
			closed.complete(statusCode);
			return null;
		}

		@Override
		public void onError(WebSocket webSocket, Throwable error) {
			closed.complete(-1);
		}

		@Override
		public void close() {
			socket.abort();
			http.shutdownNow();
		}

	}

}
