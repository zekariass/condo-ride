package com.condoride.api.notification.application;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.condoride.api.notification.application.Notice.Amount;
import com.condoride.api.notification.application.Notice.At;
import com.condoride.api.notification.application.Notice.Code;
import com.condoride.api.notification.application.Notice.Count;
import com.condoride.api.notification.application.Notice.Name;
import com.condoride.api.notification.application.Notice.Param;
import com.condoride.api.notification.application.Notice.Target;
import com.condoride.api.notification.application.Notice.TargetKind;
import com.condoride.api.notification.application.Notice.Word;
import com.condoride.api.platform.money.Money;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/**
 * Parameters and targets as they are stored. Written by hand, because messages of a year ago must stay readable
 * whatever happens to the Java records.
 */
@Component
class NoticeJson {

	private final JsonMapper json;

	NoticeJson(JsonMapper json) {
		this.json = json;
	}

	String params(Map<String, Param> params) {
		Map<String, Object> stored = new LinkedHashMap<>();
		params.forEach((name, param) -> stored.put(name, switch (param) {
			case Name value -> Map.of("en", value.en(), "am", value.am());
			case At value -> Map.of("at", value.value().toString());
			case Count value -> Map.of("count", value.value());
			case Amount value ->
				Map.of("amountMinor", value.value().amountMinor(), "currency", value.value().currency());
			case Code value -> Map.of("code", value.value());
			case Word value -> Map.of("word", value.key());
		}));
		return json.writeValueAsString(stored);
	}

	Map<String, Param> params(String stored) {
		Map<String, Param> params = new LinkedHashMap<>();
		json.readTree(stored).properties().forEach(entry -> params.put(entry.getKey(), param(entry.getValue())));
		return params;
	}

	private static Param param(JsonNode node) {
		if (node.has("en")) {
			return new Name(node.get("en").asString(), node.get("am").asString());
		}
		if (node.has("at")) {
			return new At(Instant.parse(node.get("at").asString()));
		}
		if (node.has("count")) {
			return new Count(node.get("count").asInt());
		}
		if (node.has("amountMinor")) {
			return new Amount(new Money(node.get("amountMinor").asLong(), node.get("currency").asString()));
		}
		if (node.has("code")) {
			return new Code(node.get("code").asString());
		}
		return new Word(node.get("word").asString());
	}

	String target(Target target) {
		return target == null ? null : json.writeValueAsString(targetMembers(target));
	}

	/** Also what a push carries: without {@code query} when there is none. */
	static Map<String, Object> targetMembers(Target target) {
		Map<String, Object> members = new LinkedHashMap<>();
		members.put("kind", target.kind().name());
		members.put("id", target.id().toString());
		if (target.query() != null && !target.query().isEmpty()) {
			members.put("query", target.query());
		}
		return members;
	}

	Target target(String stored) {
		if (stored == null) {
			return null;
		}
		JsonNode node = json.readTree(stored);
		Map<String, String> query = new LinkedHashMap<>();
		if (node.has("query")) {
			node.get("query").properties().forEach(entry -> query.put(entry.getKey(), entry.getValue().asString()));
		}
		return new Target(TargetKind.valueOf(node.get("kind").asString()), UUID.fromString(node.get("id").asString()),
				query);
	}

}
