package com.condoride.api.notification.infrastructure;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;

import com.condoride.api.notification.application.PushSender.Outcome;
import com.condoride.api.notification.application.PushSender.Push;
import com.condoride.api.notification.application.PushSender.Result;
import com.jayway.jsonpath.JsonPath;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/** The Expo adapter against a server on this machine that answers as Expo's documentation says; never the real one. */
@ExtendWith(OutputCaptureExtension.class)
class ExpoPushSenderTest {

	private record Request(String path, String authorization, String body) {
	}

	private record Answer(int status, String body, Duration after) {
	}

	private final List<Request> requests = new ArrayList<>();

	private final Deque<Answer> answers = new ArrayDeque<>();

	private HttpServer server;

	@BeforeEach
	void start() throws Exception {
		server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			requests.add(new Request(exchange.getRequestURI().getPath(),
					exchange.getRequestHeaders().getFirst("Authorization"),
					new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
			Answer answer = answers.remove();
			try {
				Thread.sleep(answer.after());
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			byte[] body = answer.body().getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(answer.status(), body.length);
			exchange.getResponseBody().write(body);
			exchange.close();
		});
		server.start();
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private ExpoPushSender sender(String accessToken) {
		return new ExpoPushSender(RestClient.builder(),
				new ExpoPushProperties(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/--/api/v2"),
						accessToken, Duration.ofSeconds(1), Duration.ofSeconds(2)));
	}

	private void answer(int status, String body) {
		answers.add(new Answer(status, body, Duration.ZERO));
	}

	private static Push push(String token, String platform) {
		UUID id = UUID.randomUUID();
		return new Push(id, UUID.randomUUID(), token, platform, "trips", "Title", "ጉዞዎ",
				Map.of("type", "RIDE_CANCELLED", "messageId", id.toString()), Duration.ofMinutes(10));
	}

	private static Push push(int number) {
		return push("ExponentPushToken[secret-" + number + "]", "ANDROID");
	}

	private static List<Outcome> outcomes(List<Result> results) {
		return results.stream().map(Result::outcome).toList();
	}

	@Test
	void sendsABatchAndReadsATicketForEachPush(CapturedOutput output) {
		answer(200, """
				{"data":[{"status":"ok","id":"ticket-1"},
				 {"status":"error","message":"\\"ExponentPushToken[secret-2]\\" is not registered","details":{"error":"DeviceNotRegistered"}},
				 {"status":"error","message":"slow down","details":{"error":"MessageRateExceeded"}},
				 {"status":"error","message":"no","details":{"error":"InvalidCredentials"}}]}""");
		Push android = push(1);
		Push ios = push("ExpoPushToken[secret-2]", "IOS");
		List<Result> results = sender("").send(List.of(android, ios, push(3), push(4)));

		assertThat(results).containsExactly(Result.sent("ticket-1"), Result.unregistered(),
				Result.failed("RATE_EXCEEDED"), Result.rejected("CREDENTIALS"));
		Request request = requests.getFirst();
		assertThat(request.path()).isEqualTo("/--/api/v2/push/send");
		assertThat(request.authorization()).isNull();
		Map<String, Object> first = JsonPath.read(request.body(), "$[0]");
		assertThat(first).containsEntry("to", "ExponentPushToken[secret-1]")
			.containsEntry("title", "Title")
			.containsEntry("body", "ጉዞዎ")
			.containsEntry("ttl", 600)
			.containsEntry("priority", "high")
			.containsEntry("sound", "default")
			.containsEntry("channelId", "trips")
			.containsEntry("tag", android.messageId().toString())
			.doesNotContainKey("collapseId");
		assertThat(JsonPath.<String>read(request.body(), "$[0].data.messageId")).isEqualTo(android.messageId().toString());
		assertThat(JsonPath.<String>read(request.body(), "$[1].collapseId")).isEqualTo(ios.messageId().toString());
		assertThat(output).doesNotContain("secret", "ጉዞዎ");
	}

	@Test
	void usesTheAccessTokenOnlyWhenThereIsOne() {
		answer(200, "{\"data\":[{\"status\":\"ok\",\"id\":\"t\"}]}");
		sender("expo-access").send(List.of(push(1)));
		assertThat(requests.getFirst().authorization()).isEqualTo("Bearer expo-access");
	}

	@Test
	void aMalformedTokenNeverReachesExpo() {
		answer(200, "{\"data\":[{\"status\":\"ok\",\"id\":\"t\"}]}");
		assertThat(outcomes(sender(null).send(List.of(push("nonsense", "IOS"), push(1)))))
			.containsExactly(Outcome.UNREGISTERED, Outcome.SENT);
		assertThat(sender(null).send(List.of(push("nonsense", "IOS")))).containsExactly(Result.unregistered());
		assertThat(requests).hasSize(1);
	}

	@Test
	void findsTheOnePushThatSpoilsTheBatch() {
		String refused = "{\"errors\":[{\"code\":\"PUSH_TOO_MANY_EXPERIENCE_IDS\",\"message\":\"secret\"}]}";
		answer(400, refused);
		answer(200, "{\"data\":[{\"status\":\"ok\",\"id\":\"a\"},{\"status\":\"ok\",\"id\":\"b\"}]}");
		answer(400, refused);
		answer(400, refused);
		answer(200, "{\"data\":[{\"status\":\"ok\",\"id\":\"d\"}]}");
		assertThat(sender("").send(IntStream.range(0, 4).mapToObj(ExpoPushSenderTest::push).toList())).containsExactly(
				Result.sent("a"), Result.sent("b"), Result.rejected("HTTP_400"), Result.sent("d"));
	}

	@Test
	void troubleAtExpoIsWorthAnotherTry(CapturedOutput output) {
		answer(429, "{\"errors\":[{\"code\":\"TOO_MANY_REQUESTS\"}]}");
		answer(503, "secret");
		answer(200, "{\"data\":[]}");
		for (String code : List.of("HTTP_429", "HTTP_503", "BAD_ANSWER")) {
			assertThat(sender("").send(List.of(push(1)))).containsExactly(Result.failed(code));
		}
		answer(401, "{\"errors\":[{\"code\":\"UNAUTHORIZED\"}]}");
		assertThat(sender("").send(List.of(push(1)))).containsExactly(Result.rejected("HTTP_401"));
		// Last, because the server is busy with it for longer than the sender waits.
		answers.add(new Answer(200, "{}", Duration.ofSeconds(3)));
		assertThat(sender("").send(List.of(push(1)))).containsExactly(Result.failed("UNREACHABLE"));
		assertThat(output).doesNotContain("secret");
	}

	@Test
	void readsReceipts() {
		answer(200, """
				{"data":{"a":{"status":"ok"},
				 "b":{"status":"error","message":"gone","details":{"error":"DeviceNotRegistered"}}}}""");
		Map<String, Result> receipts = sender("").receipts(List.of("a", "b", "c"));
		assertThat(receipts).containsOnlyKeys("a", "b");
		assertThat(receipts.get("a").errorCode()).isNull();
		assertThat(receipts.get("b")).isEqualTo(Result.unregistered());
		assertThat(requests.getFirst().path()).isEqualTo("/--/api/v2/push/getReceipts");
		assertThat(JsonPath.<List<String>>read(requests.getFirst().body(), "$.ids")).containsExactly("a", "b", "c");

		answer(500, "");
		assertThat(sender("").receipts(List.of("a"))).isEmpty();
	}

}
