package com.condoride.api.notification.infrastructure;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import com.condoride.api.notification.application.PushSender;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Expo's push service, which passes messages on to Google and Apple
 * (docs.expo.dev/push-notifications/sending-notifications). A ticket says that Expo took the message, a receipt some
 * minutes later whether Google or Apple did. Neither says that the phone showed it.
 *
 * <p>Answers and error messages can repeat the token, so only status and error codes are logged.
 */
@Component
@ConditionalOnProperty(name = DevPushInbox.PROVIDER_PROPERTY, havingValue = "expo")
class ExpoPushSender implements PushSender {

	private static final Logger log = LoggerFactory.getLogger(ExpoPushSender.class);

	private static final Pattern TOKEN = Pattern.compile("^Expo(nent)?PushToken\\[[^\\]]+]$");

	private final RestClient client;

	ExpoPushSender(RestClient.Builder builder, ExpoPushProperties properties) {
		SimpleClientHttpRequestFactory requests = new SimpleClientHttpRequestFactory();
		requests.setConnectTimeout(properties.connectTimeout());
		requests.setReadTimeout(properties.readTimeout());
		RestClient.Builder configured = builder.clone()
			.baseUrl(properties.baseUrl().toString())
			.requestFactory(requests);
		if (properties.accessToken() != null && !properties.accessToken().isBlank()) {
			configured.defaultHeaders(headers -> headers.setBearerAuth(properties.accessToken()));
		}
		this.client = configured.build();
	}

	@Override
	public List<Result> send(List<Push> batch) {
		// One malformed token would make Expo refuse the whole request.
		List<Push> valid = batch.stream().filter(push -> TOKEN.matcher(push.token()).matches()).toList();
		var results = (valid.isEmpty() ? List.<Result>of() : request(valid)).iterator();
		return batch.stream()
			.map(push -> TOKEN.matcher(push.token()).matches() ? results.next() : Result.unregistered())
			.toList();
	}

	private List<Result> request(List<Push> batch) {
		try {
			Tickets answer = client.post()
				.uri("/push/send")
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_JSON)
				.body(batch.stream().map(ExpoPushSender::message).toList())
				.retrieve()
				.body(Tickets.class);
			if (answer == null || answer.data() == null || answer.data().size() != batch.size()) {
				log.error("Expo answered without a ticket for every push");
				return all(batch, Result.failed("BAD_ANSWER"));
			}
			return answer.data().stream().map(ExpoPushSender::result).toList();
		}
		catch (RestClientResponseException ex) {
			int status = ex.getStatusCode().value();
			if (status == 429 || status >= 500) {
				log.warn("Expo push service answered {}", status);
				return all(batch, Result.failed("HTTP_" + status));
			}
			if (status == 400 && batch.size() > 1) {
				// Refused as a whole because of one of them, for example a token of another Expo project: find it.
				List<Result> halves = new ArrayList<>(request(batch.subList(0, batch.size() / 2)));
				halves.addAll(request(batch.subList(batch.size() / 2, batch.size())));
				return halves;
			}
			log.error("Expo push service refused a request with {}", status);
			return all(batch, Result.rejected("HTTP_" + status));
		}
		catch (RestClientException ex) {
			log.warn("Expo push service cannot be reached ({})", ex.getClass().getSimpleName());
			return all(batch, Result.failed("UNREACHABLE"));
		}
	}

	@Override
	public Map<String, Result> receipts(Collection<String> refs) {
		try {
			Receipts answer = client.post()
				.uri("/push/getReceipts")
				.contentType(MediaType.APPLICATION_JSON)
				.accept(MediaType.APPLICATION_JSON)
				.body(Map.of("ids", refs))
				.retrieve()
				.body(Receipts.class);
			Map<String, Result> results = new HashMap<>();
			if (answer != null && answer.data() != null) {
				answer.data().forEach((id, receipt) -> results.put(id, result(receipt)));
			}
			return results;
		}
		catch (RestClientResponseException ex) {
			log.warn("Expo push service answered {} when asked for receipts", ex.getStatusCode().value());
		}
		catch (RestClientException ex) {
			log.warn("Expo push service cannot be reached for receipts ({})", ex.getClass().getSimpleName());
		}
		return Map.of();
	}

	private static Message message(Push push) {
		boolean ios = "IOS".equals(push.platform());
		String id = push.messageId().toString();
		// A push that is sent twice replaces itself. Not collapseId on Android: Google keeps only four of them for a phone
		// that is offline, and drops the other messages.
		return new Message(push.token(), push.title(), push.body(), push.data(), Math.max(0, push.timeToLive().toSeconds()),
				"high", "default", push.channelId(), ios ? null : id, ios ? id : null);
	}

	private static Result result(Ticket ticket) {
		if ("ok".equals(ticket.status())) {
			return Result.sent(ticket.id());
		}
		String error = ticket.details() == null || ticket.details().error() == null ? "UNKNOWN" : ticket.details().error();
		return switch (error) {
			case "DeviceNotRegistered" -> Result.unregistered();
			case "MessageRateExceeded" -> Result.failed("RATE_EXCEEDED");
			case "MessageTooBig" -> Result.rejected("TOO_BIG");
			case "InvalidCredentials", "MismatchSenderId" -> {
				log.error("The push credentials of the Expo project are wrong: {}", error);
				yield Result.rejected("CREDENTIALS");
			}
			default -> Result.rejected("PROVIDER_ERROR");
		};
	}

	private static List<Result> all(List<Push> batch, Result result) {
		return batch.stream().map(push -> result).toList();
	}

	@JsonInclude(JsonInclude.Include.NON_NULL)
	record Message(String to, String title, String body, Map<String, Object> data, long ttl, String priority,
			String sound, String channelId, String tag, String collapseId) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Tickets(List<Ticket> data) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Receipts(Map<String, Ticket> data) {
	}

	/** Also a receipt, which has no id. */
	@JsonIgnoreProperties(ignoreUnknown = true)
	record Ticket(String status, String id, Details details) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	record Details(String error) {
	}

}
