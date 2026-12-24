package com.condoride.api.platform.web.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.Principal;
import java.util.HexFormat;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.condoride.api.platform.web.problem.ApiException;
import com.condoride.api.platform.web.problem.ErrorCode;

import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.ContentCachingResponseWrapper;
import org.springframework.web.util.WebUtils;

/**
 * Applies the idempotency contract to handlers annotated with {@link Idempotent}.
 * Scope = caller + method + request URI, so the same key on two different resources never collides.
 * Responses with status below 500 are stored and replayed; a 5xx or an unresolved exception frees the key.
 */
@Component
class IdempotencyInterceptor implements HandlerInterceptor {

	private static final Pattern KEY_FORMAT = Pattern.compile("[A-Za-z0-9-]{16,64}");

	private static final String ATTR_SCOPE = IdempotencyInterceptor.class.getName() + ".scope";

	private static final String ATTR_KEY = IdempotencyInterceptor.class.getName() + ".key";

	private final IdempotencyStore store;

	IdempotencyInterceptor(IdempotencyStore store) {
		this.store = store;
	}

	@Override
	public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
			throws Exception {
		if (!(handler instanceof HandlerMethod method) || !method.hasMethodAnnotation(Idempotent.class)) {
			return true;
		}
		String key = request.getHeader(Idempotent.HEADER);
		if (key == null || !KEY_FORMAT.matcher(key).matches()) {
			throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED);
		}
		CachedBodyRequest cached = WebUtils.getNativeRequest(request, CachedBodyRequest.class);
		byte[] body = cached != null ? cached.body() : new byte[0];
		String scope = scopeOf(request);
		IdempotencyStore.Outcome outcome = store.begin(scope, key, sha256(body));
		switch (outcome) {
			case IdempotencyStore.Started started -> {
				request.setAttribute(ATTR_SCOPE, scope);
				request.setAttribute(ATTR_KEY, key);
				return true;
			}
			case IdempotencyStore.Replay replay -> {
				response.setStatus(replay.status());
				response.setHeader(Idempotent.REPLAYED_HEADER, "true");
				if (replay.contentType() != null) {
					response.setContentType(replay.contentType());
				}
				if (replay.body() != null) {
					response.getOutputStream().write(replay.body().getBytes(StandardCharsets.UTF_8));
				}
				return false;
			}
			case IdempotencyStore.Mismatch mismatch -> throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED);
			case IdempotencyStore.InProgress inProgress -> throw new ApiException(ErrorCode.REQUEST_IN_PROGRESS);
		}
	}

	@Override
	public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
			Exception ex) {
		String scope = (String) request.getAttribute(ATTR_SCOPE);
		String key = (String) request.getAttribute(ATTR_KEY);
		if (scope == null || key == null) {
			return;
		}
		int status = response.getStatus();
		ContentCachingResponseWrapper cached = WebUtils.getNativeResponse(response,
				ContentCachingResponseWrapper.class);
		if (ex != null || status >= 500 || cached == null) {
			store.release(scope, key);
			return;
		}
		String body = new String(cached.getContentAsByteArray(), StandardCharsets.UTF_8);
		store.complete(scope, key, status, response.getContentType(), body);
	}

	private static String scopeOf(HttpServletRequest request) {
		Principal principal = request.getUserPrincipal();
		String caller = principal != null ? principal.getName() : "anonymous";
		return caller + " " + request.getMethod() + " " + request.getRequestURI();
	}

	private static String sha256(byte[] body) {
		try {
			return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
