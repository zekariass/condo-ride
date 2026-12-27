package com.condoride.api;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.jayway.jsonpath.JsonPath;

import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.util.UriComponentsBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/** Builds a well-formed request for any endpoint from the OpenAPI contract: right in form, about nothing that exists. */
public final class SampleRequests {

	private static final List<String> TEXTS = List.of("Sample text", "sample", "SAMPLE", "07:00", "123456", "SC-ABCDE",
			"TERMS", "en", "ANDROID", "image/jpeg", "sample-1", "s".repeat(43), UUID.randomUUID().toString());

	private final Map<String, Object> contract;

	public SampleRequests(MockMvc mvc) throws Exception {
		this.contract = JsonPath.read(mvc.perform(get("/v3/api-docs/all"))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8), "$");
	}

	/** @param path the pattern of the mapping, for example {@code /v1/bookings/{id}} */
	public MockHttpServletRequestBuilder to(String method, String path) {
		return to(method, path, Map.of());
	}

	/** @param known the path variables that are about something that exists */
	public MockHttpServletRequestBuilder to(String method, String path, Map<String, ?> known) {
		Map<String, Object> operation = map(map(map(contract, "paths"), path), method.toLowerCase());
		var address = UriComponentsBuilder.fromPath(path);
		Map<String, Object> variables = new LinkedHashMap<>();
		for (Map<String, Object> parameter : maps(operation.get("parameters"))) {
			String name = (String) parameter.get("name");
			if ("path".equals(parameter.get("in"))) {
				variables.put(name, known.containsKey(name) ? known.get(name) : value(map(parameter, "schema")));
			}
			else if ("query".equals(parameter.get("in")) && Boolean.TRUE.equals(parameter.get("required"))) {
				address.queryParam(name, value(map(parameter, "schema")));
			}
		}
		MockHttpServletRequestBuilder request = request(HttpMethod.valueOf(method),
				address.buildAndExpand(variables).toUri());
		request.header("Idempotency-Key", UUID.randomUUID().toString());
		if (operation.get("requestBody") instanceof Map<?, ?> body) {
			Object schema = map(map(cast(body), "content"), MediaType.APPLICATION_JSON_VALUE).get("schema");
			request.contentType(MediaType.APPLICATION_JSON).content(json(value(cast(schema))));
		}
		return request;
	}

	private Object value(Map<String, Object> schema) {
		if (schema.get("$ref") instanceof String ref) {
			return value(map(map(map(contract, "components"), "schemas"), ref.substring(ref.lastIndexOf('/') + 1)));
		}
		for (String choice : List.of("anyOf", "oneOf", "allOf")) {
			if (schema.containsKey(choice)) {
				return value(maps(schema.get(choice)).getFirst());
			}
		}
		if (schema.get("enum") instanceof List<?> values) {
			return values.getFirst();
		}
		Object type = schema.get("type") instanceof List<?> types ? types.getFirst() : schema.get("type");
		return switch (String.valueOf(type)) {
			case "string" -> text(schema);
			case "integer", "number" -> schema.getOrDefault("minimum", 1);
			case "boolean" -> true;
			case "array" -> List.of(value(map(schema, "items")));
			default -> {
				Map<String, Object> members = new LinkedHashMap<>();
				if (schema.get("required") instanceof List<?> required) {
					required.forEach(name -> members.put((String) name, "currency".equals(name) ? "ETB" : value(map(map(schema, "properties"), (String) name))));
				}
				yield members;
			}
		};
	}

	private static String text(Map<String, Object> schema) {
		String fixed = switch (String.valueOf(schema.get("format"))) {
			case "uuid" -> UUID.randomUUID().toString();
			case "date" -> "2030-01-01";
			case "date-time" -> "2030-01-01T04:00:00Z";
			case "email" -> "sample@example.com";
			case "uri" -> "https://example.com/";
			default -> null;
		};
		if (fixed != null) {
			return fixed;
		}
		int shortest = schema.get("minLength") instanceof Integer length ? length : 0;
		int longest = schema.get("maxLength") instanceof Integer length ? length : Integer.MAX_VALUE;
		String pattern = (String) schema.getOrDefault("pattern", "(?s).*");
		return TEXTS.stream()
			.map(text -> text.length() < shortest ? text + "s".repeat(shortest - text.length()) : text)
			.filter(text -> text.length() <= longest && text.matches(pattern))
			.findFirst()
			.orElseThrow(() -> new IllegalStateException("No sample text for " + schema));
	}

	private static String json(Object value) {
		return switch (value) {
			case Map<?, ?> map -> map.entrySet()
				.stream()
				.map(member -> "\"" + member.getKey() + "\":" + json(member.getValue()))
				.collect(java.util.stream.Collectors.joining(",", "{", "}"));
			case List<?> list -> list.stream().map(SampleRequests::json).toList().toString();
			case String text -> "\"" + text + "\"";
			default -> value.toString();
		};
	}

	private static Map<String, Object> map(Map<String, Object> parent, String name) {
		if (!(parent.get(name) instanceof Map<?, ?> child)) {
			throw new IllegalStateException("The contract has no " + name + " in " + parent.keySet());
		}
		return cast(child);
	}

	private static List<Map<String, Object>> maps(Object list) {
		return list == null ? List.of() : ((List<?>) list).stream().map(SampleRequests::cast).toList();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> cast(Object map) {
		return (Map<String, Object>) map;
	}

}
