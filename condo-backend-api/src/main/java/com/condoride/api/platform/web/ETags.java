package com.condoride.api.platform.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Content ETags for cacheable reads such as reference data (API specification §1.6). The tag is a hash of the JSON
 * body, so it changes exactly when the content does; {@code If-None-Match} with the current tag returns 304.
 */
public final class ETags {

	private ETags() {
	}

	public static <T> ResponseEntity<T> cacheable(T body, JsonMapper json, String ifNoneMatch, CacheControl cache) {
		String etag = "\"" + sha256(json.writeValueAsString(body)).substring(0, 32) + "\"";
		if (matches(ifNoneMatch, etag)) {
			return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(cache).build();
		}
		return ResponseEntity.ok().eTag(etag).cacheControl(cache).body(body);
	}

	static boolean matches(String ifNoneMatch, String etag) {
		if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
			return false;
		}
		for (String candidate : ifNoneMatch.split(",")) {
			String value = candidate.trim().replaceFirst("^W/", "");
			if (value.equals("*") || value.equals(etag)) {
				return true;
			}
		}
		return false;
	}

	private static String sha256(String value) {
		try {
			return HexFormat.of()
				.formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
