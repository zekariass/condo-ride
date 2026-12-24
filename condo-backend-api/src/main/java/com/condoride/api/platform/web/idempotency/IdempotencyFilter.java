package com.condoride.api.platform.web.idempotency;

import java.io.IOException;
import java.io.InputStream;
import java.util.Set;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.condoride.api.platform.web.problem.ErrorCode;
import com.condoride.api.platform.web.problem.ProblemResponseWriter;

import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * For state-changing requests that carry an {@code Idempotency-Key}, buffers the request body (so it can be
 * hashed) and the response body (so it can be stored). The decision itself is made by
 * {@link IdempotencyInterceptor}, which knows whether the handler is {@link Idempotent}.
 * Registered as a plain filter bean, so it runs after the Spring Security chain and sees the caller.
 */
@Component
class IdempotencyFilter extends OncePerRequestFilter {

	/** Bodies of (I) requests are small JSON documents; anything larger is refused before buffering. */
	static final int MAX_BODY_BYTES = 256 * 1024;

	private static final Set<String> METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

	private final ProblemResponseWriter problems;

	IdempotencyFilter(ProblemResponseWriter problems) {
		this.problems = problems;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !METHODS.contains(request.getMethod()) || request.getHeader(Idempotent.HEADER) == null;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		byte[] body = readBounded(request.getInputStream());
		if (body == null) {
			problems.write(response, ErrorCode.PAYLOAD_TOO_LARGE);
			return;
		}
		ContentCachingResponseWrapper cachingResponse = new ContentCachingResponseWrapper(response);
		try {
			chain.doFilter(new CachedBodyRequest(request, body), cachingResponse);
		}
		finally {
			cachingResponse.copyBodyToResponse();
		}
	}

	private static byte[] readBounded(InputStream in) throws IOException {
		byte[] bytes = in.readNBytes(MAX_BODY_BYTES + 1);
		return bytes.length > MAX_BODY_BYTES ? null : bytes;
	}

}
