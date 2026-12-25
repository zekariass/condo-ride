package com.condoride.api.platform.web.problem;

import java.io.IOException;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

/**
 * Writes problem responses outside the MVC layer: authentication and authorisation failures raised by the
 * Spring Security filter chain, and early rejections in servlet filters.
 */
@Component
public class ProblemResponseWriter {

	private final Problems problems;

	private final JsonMapper json;

	ProblemResponseWriter(Problems problems, JsonMapper json) {
		this.problems = problems;
		this.json = json;
	}

	public void write(HttpServletResponse response, ErrorCode code) throws IOException {
		write(response, problems.of(code));
	}

	/** With the message {@code detailKey} instead of the code's own detail. */
	public void write(HttpServletResponse response, ErrorCode code, String detailKey) throws IOException {
		write(response, problems.of(code, detailKey));
	}

	public void write(HttpServletResponse response, ProblemDetail problem) throws IOException {
		response.setStatus(problem.getStatus());
		response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
		response.setCharacterEncoding("UTF-8");
		json.writeValue(response.getOutputStream(), problem);
	}

	public AuthenticationEntryPoint authenticationEntryPoint() {
		return (request, response, ex) -> write(response, ErrorCode.UNAUTHENTICATED);
	}

	public AccessDeniedHandler accessDeniedHandler() {
		return (request, response, ex) -> write(response, ErrorCode.FORBIDDEN);
	}

}
